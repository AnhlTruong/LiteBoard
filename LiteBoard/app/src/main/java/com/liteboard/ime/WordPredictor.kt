package com.liteboard.ime

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * 5,200+ Word Offline Dictionary + On-Device Adaptive N-gram (Bigram & Trigram) Learning Engine.
 *
 * Example: When the user types "lên hải thần đi" repeatedly:
 * - Learns unigrams: lên, hải, thần, đi
 * - Learns bigrams: "lên" -> "hải", "hải" -> "thần", "thần" -> "đi"
 * - Learns trigrams: "lên hải" -> "thần", "hải thần" -> "đi"
 * Next time the user types "lên ", it suggests "hải" -> then "thần" -> then "đi" automatically!
 */
class WordPredictor(context: Context, private val prefs: Prefs) {

    private val appContext = context.applicationContext
    private val lmFile = File(appContext.filesDir, "user_lm_v1.txt")

    // Fast O(1) prefix buckets for 5,200+ base dictionary words
    private val prefixBuckets = ConcurrentHashMap<Char, List<String>>()

    // Adaptive on-device language model
    private val unigrams = HashMap<String, Int>()
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    private val trigrams = HashMap<String, HashMap<String, Int>>()
    private val lock = Any()
    private var pendingWrites = 0

    // Built-in Vietnamese & English common next-word suggestions (fallback when user hasn't trained)
    private val builtinBigrams: Map<String, List<String>> = mapOf(
        "cảm" to listOf("ơn", "giác", "thấy"),
        "xin" to listOf("chào", "lỗi", "phép"),
        "chào" to listOf("bạn", "anh", "chị"),
        "tạm" to listOf("biệt", "thời", "ổn"),
        "chúc" to listOf("mừng", "bạn", "ngủ"),
        "ngủ" to listOf("ngon", "sớm", "trưa"),
        "hôm" to listOf("nay", "qua", "kia"),
        "ngày" to listOf("mai", "hôm", "mới"),
        "cuối" to listOf("tuần", "cùng", "tháng"),
        "đầu" to listOf("tiên", "tuần", "tư"),
        "thời" to listOf("gian", "tiết", "điểm"),
        "công" to listOf("việc", "ty", "nghệ"),
        "báo" to listOf("cáo", "tin", "chí"),
        "kế" to listOf("toán", "hoạch", "tiếp"),
        "tài" to listOf("chính", "liệu", "khoản"),
        "kiểm" to listOf("tra", "toán", "soát"),
        "dữ" to listOf("liệu", "kiện", "dội"),
        "hệ" to listOf("thống", "quả", "điều"),
        "ứng" to listOf("dụng", "viên", "phó"),
        "bàn" to listOf("phím", "bạc", "giao"),
        "điện" to listOf("thoại", "tử", "lực"),
        "máy" to listOf("tính", "ảnh", "lạnh"),
        "giao" to listOf("diện", "hàng", "tiếp"),
        "cài" to listOf("đặt", "lại", "thêm"),
        "cập" to listOf("nhật", "bến", "kê"),
        "hoàn" to listOf("thành", "toàn", "hảo"),
        "chuẩn" to listOf("bị", "mực", "xác"),
        "không" to listOf("có", "phải", "biết"),
        "được" to listOf("rồi", "không", "chưa"),
        "chưa" to listOf("có", "biết", "xong"),
        "chúng" to listOf("ta", "tôi", "mình"),
        "mình" to listOf("đang", "sẽ", "đã"),
        "bạn" to listOf("ơi", "có", "đang"),
        "đang" to listOf("làm", "đi", "chờ"),
        "sắp" to listOf("xếp", "tới", "xong"),
        "nhắn" to listOf("tin", "lại", "cho"),
        "gửi" to listOf("bạn", "lại", "file"),
        "làm" to listOf("việc", "bài", "gì"),
        "học" to listOf("tập", "bài", "hành"),
        "đi" to listOf("làm", "học", "chơi"),
        "ăn" to listOf("cơm", "uống", "sáng"),
        "uống" to listOf("nước", "cà", "trà"),
        "cà" to listOf("phê", "chua", "rốt"),
        "trà" to listOf("sữa", "đá", "đào"),
        "thành" to listOf("phố", "công", "viên"),
        "gia" to listOf("đình", "nhập", "tăng"),
        "sức" to listOf("khỏe", "mạnh", "ép"),
        "quản" to listOf("lý", "trị", "cáo"),
        "phát" to listOf("triển", "hiện", "hành"),
        "thiết" to listOf("kế", "bị", "lập"),
        "chỉnh" to listOf("sửa", "lại", "trang"),
        "sao" to listOf("chép", "lưu", "vậy"),
        "thanh" to listOf("toán", "niên", "lịch"),
        "chuyển" to listOf("khoản", "đổi", "sang"),
        "ngân" to listOf("hàng", "sách", "lượng"),
        "hóa" to listOf("đơn", "học", "chất"),
        "giảm" to listOf("giá", "bớt", "sút"),
        "bảo" to listOf("mật", "hành", "vệ"),
        "riêng" to listOf("tư", "biệt", "mình"),
        "ngoại" to listOf("tuyến", "ngữ", "hình"),
        "trực" to listOf("tuyến", "tiếp", "nhật"),
        "tiếng" to listOf("Việt", "Anh", "Trung"),
        "Việt" to listOf("Nam", "hóa", "ngữ"),
        "thank" to listOf("you", "god", "goodness"),
        "good" to listOf("morning", "night", "luck"),
        "see" to listOf("you", "ya", "soon"),
        "let" to listOf("me", "us", "know")
    )

    init {
        thread(start = true, isDaemon = true, name = "LiteBoardDictInit") {
            loadRawDictionary()
            loadUserModel()
        }
    }

    private fun loadRawDictionary() {
        try {
            val grouped = HashMap<Char, MutableList<String>>()
            appContext.resources.openRawResource(R.raw.vi_dict).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { line ->
                        line.split(' ').forEach { token ->
                            val w = token.trim()
                            if (w.length >= 2) {
                                val key = w[0].lowercaseChar()
                                grouped.getOrPut(key) { mutableListOf() }.add(w)
                            }
                        }
                    }
                }
            }
            grouped.forEach { (k, v) -> prefixBuckets[k] = v.distinct() }
        } catch (_: Exception) {
            // Safe fallback
        }
    }

    private fun loadUserModel() {
        if (!lmFile.exists()) return
        try {
            synchronized(lock) {
                lmFile.forEachLine(Charsets.UTF_8) { line ->
                    val parts = line.split('\t')
                    if (parts.size < 3) return@forEachLine
                    val count = parts.last().toIntOrNull() ?: return@forEachLine
                    when (parts[0]) {
                        "U" -> unigrams[parts[1]] = count
                        "B" -> if (parts.size >= 4) {
                            bigrams.getOrPut(parts[1]) { HashMap() }[parts[2]] = count
                        }
                        "T" -> if (parts.size >= 4) {
                            trigrams.getOrPut(parts[1]) { HashMap() }[parts[2]] = count
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore malformed lines
        }
    }

    private fun persistUserModelAsync() {
        val snapshot = StringBuilder()
        synchronized(lock) {
            unigrams.forEach { (w, c) -> snapshot.append("U\t").append(w).append('\t').append(c).append('\n') }
            bigrams.forEach { (prev, nextMap) ->
                nextMap.forEach { (next, c) ->
                    snapshot.append("B\t").append(prev).append('\t').append(next).append('\t').append(c).append('\n')
                }
            }
            trigrams.forEach { (ctx, nextMap) ->
                nextMap.forEach { (next, c) ->
                    snapshot.append("T\t").append(ctx).append('\t').append(next).append('\t').append(c).append('\n')
                }
            }
        }
        val payload = snapshot.toString()
        thread(start = true, isDaemon = true, name = "LiteBoardLMSave") {
            try {
                lmFile.writeText(payload, Charsets.UTF_8)
            } catch (_: Exception) {
                // Ignore IO error
            }
        }
    }

    /**
     * Learns word frequency + bigram (prev1 -> word) + trigram ("prev2 prev1" -> word).
     */
    fun learnSequence(prev2: String, prev1: String, word: String) {
        if (!prefs.smartLearningEnabled) return
        val w = sanitizeWord(word) ?: return
        val p1 = sanitizeWord(prev1)
        val p2 = sanitizeWord(prev2)

        var shouldPersist = false
        synchronized(lock) {
            unigrams[w] = (unigrams[w] ?: 0) + 1
            if (p1 != null) {
                val bMap = bigrams.getOrPut(p1) { HashMap() }
                bMap[w] = (bMap[w] ?: 0) + 1
                if (p2 != null) {
                    val key = "$p2 $p1"
                    val tMap = trigrams.getOrPut(key) { HashMap() }
                    tMap[w] = (tMap[w] ?: 0) + 1
                }
            }
            // Keep memory footprint tiny (cap at 1,500 unigrams, 1,500 bigrams, 1,500 trigrams)
            if (unigrams.size > 1500) trimLowest(unigrams)
            if (bigrams.size > 1500) bigrams.remove(bigrams.keys.first())
            if (trigrams.size > 1500) trigrams.remove(trigrams.keys.first())

            pendingWrites++
            if (pendingWrites >= 3) {
                pendingWrites = 0
                shouldPersist = true
            }
        }
        if (shouldPersist) {
            persistUserModelAsync()
        }
    }

    fun flushNow() {
        synchronized(lock) {
            if (pendingWrites == 0) return
            pendingWrites = 0
        }
        persistUserModelAsync()
    }

    /**
     * Predicts the next word right after Space using:
     * 1) Learned Trigrams ("prev2 prev1" -> next)  [highest priority — exact phrase recall!]
     * 2) Learned Bigrams  ("prev1" -> next)
     * 3) Built-in Vietnamese/English Bigrams
     */
    fun suggestNext(prev2: String, prev1: String, limit: Int = 3): List<String> {
        val p1 = sanitizeWord(prev1) ?: return emptyList()
        val p2 = sanitizeWord(prev2)
        val results = LinkedHashSet<String>()

        synchronized(lock) {
            if (p2 != null) {
                val triKey = "$p2 $p1"
                trigrams[triKey]?.entries
                    ?.sortedByDescending { it.value }
                    ?.take(limit)
                    ?.forEach { results.add(it.key) }
            }
            if (results.size < limit) {
                bigrams[p1]?.entries
                    ?.sortedByDescending { it.value }
                    ?.take(limit)
                    ?.forEach { results.add(it.key) }
            }
        }

        if (results.size < limit) {
            builtinBigrams[p1]?.forEach {
                results.add(it)
                if (results.size >= limit) return@forEach
            }
        }
        return results.take(limit)
    }

    /**
     * Suggests completions for the currently typed [prefix], prioritizing:
     * 1) Context-matched learned Trigrams / Bigrams starting with [prefix]
     * 2) User's frequently typed Unigrams starting with [prefix]
     * 3) 5,200+ word offline dictionary starting with [prefix]
     */
    fun suggest(prefix: String, prev2: String = "", prev1: String = "", limit: Int = 3): List<String> {
        if (prefix.isBlank()) return emptyList()
        val lower = prefix.lowercase()
        val isCapitalized = prefix[0].isUpperCase()
        val p1 = sanitizeWord(prev1)
        val p2 = sanitizeWord(prev2)
        val matches = LinkedHashSet<String>()

        synchronized(lock) {
            // 1. Contextual trigram/bigram boost while typing prefix
            if (p2 != null && p1 != null) {
                trigrams["$p2 $p1"]?.entries
                    ?.asSequence()
                    ?.filter { it.key.startsWith(lower) && it.key != lower }
                    ?.sortedByDescending { it.value }
                    ?.take(limit)
                    ?.forEach { matches.add(applyCase(it.key, isCapitalized)) }
            }
            if (matches.size < limit && p1 != null) {
                bigrams[p1]?.entries
                    ?.asSequence()
                    ?.filter { it.key.startsWith(lower) && it.key != lower }
                    ?.sortedByDescending { it.value }
                    ?.take(limit)
                    ?.forEach { matches.add(applyCase(it.key, isCapitalized)) }
            }
            // 2. Personal unigrams
            if (matches.size < limit) {
                unigrams.entries
                    .asSequence()
                    .filter { it.key.startsWith(lower) && it.key != lower }
                    .sortedByDescending { it.value }
                    .take(limit)
                    .forEach { matches.add(applyCase(it.key, isCapitalized)) }
            }
        }

        // 3. 5,200+ word offline dictionary
        if (matches.size < limit) {
            val bucket = prefixBuckets[lower[0]]
            if (bucket != null) {
                for (word in bucket) {
                    val wLower = word.lowercase()
                    if (wLower.startsWith(lower) && wLower != lower) {
                        matches.add(applyCase(word, isCapitalized))
                        if (matches.size >= limit) break
                    }
                }
            }
        }
        return matches.take(limit)
    }

    private fun sanitizeWord(raw: String): String? {
        val clean = raw.trim().lowercase()
        if (clean.length < 2 || clean.length > 24) return null
        if (!clean.any { it.isLetter() }) return null
        if (clean.contains('\t') || clean.contains('\n') || clean.contains(' ')) return null
        return clean
    }

    private fun trimLowest(map: HashMap<String, Int>) {
        val minKey = map.minByOrNull { it.value }?.key
        if (minKey != null) map.remove(minKey)
    }

    private fun applyCase(word: String, capitalize: Boolean): String {
        if (!capitalize || word.isEmpty()) return word
        return word.replaceFirstChar { it.uppercaseChar() }
    }

    companion object {
        fun getLearnedStats(context: Context): Pair<Int, Int> {
            val f = File(context.filesDir, "user_lm_v1.txt")
            if (!f.exists()) return 0 to 0
            var words = 0
            var phrases = 0
            try {
                f.forEachLine(Charsets.UTF_8) { line ->
                    if (line.startsWith("U\t")) words++
                    else if (line.startsWith("B\t") || line.startsWith("T\t")) phrases++
                }
            } catch (_: Exception) {
                return 0 to 0
            }
            return words to phrases
        }

        fun clearLearnedData(context: Context) {
            File(context.filesDir, "user_lm_v1.txt").delete()
        }
    }
}
