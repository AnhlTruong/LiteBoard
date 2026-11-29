package com.liteboard.ime

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

data class SuggestionResult(
    val slots: List<String>,
    val autoCorrectWord: String? = null,
    val highlightIndex: Int = -1
)

class WordPredictor(context: Context, private val prefs: Prefs) {

    private val appContext = context.applicationContext
    private val lmFile = File(appContext.filesDir, "user_lm_v1.txt")

    private val prefixBuckets = ConcurrentHashMap<Char, List<String>>()
    private val dictSet = ConcurrentHashMap.newKeySet<String>()
    private val wordsByLength = ConcurrentHashMap<Int, List<String>>()
    private val highFreqByLength = ConcurrentHashMap<Int, List<String>>()
    private val staticBigrams = ConcurrentHashMap<String, List<String>>()
    private val staticTrigrams = ConcurrentHashMap<String, List<String>>()
    private val staticBigramSet = ConcurrentHashMap.newKeySet<String>()

    private val unigrams = HashMap<String, Int>()
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    private val trigrams = HashMap<String, HashMap<String, Int>>()
    private val lock = Any()
    private var pendingWrites = 0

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
        "the" to listOf("invoice", "report", "file"),
        "please" to listOf("send", "check", "update"),
        "send" to listOf("the", "me", "file"),
        "thank" to listOf("you", "god", "goodness"),
        "good" to listOf("morning", "night", "luck"),
        "see" to listOf("you", "ya", "soon"),
        "let" to listOf("me", "us", "know")
    )

    init {
        thread(start = true, isDaemon = true, name = "LiteBoardDictInit") {
            loadCompressedDictionary()
            loadCompressedPhrases()
            loadUserModel()
        }
    }

    /**
     * Streams the GZIP-compressed ~18,000+ word dictionary off-thread in ~30ms!
     */
    private fun loadCompressedDictionary() {
        try {
            val grouped = HashMap<Char, MutableList<String>>()
            val byLen = HashMap<Int, MutableList<String>>()
            val hiByLen = HashMap<Int, MutableList<String>>()
            var wordRank = 0

            appContext.resources.openRawResource(R.raw.vi_dict).use { rawStream ->
                GZIPInputStream(rawStream).use { gzStream ->
                    BufferedReader(InputStreamReader(gzStream, Charsets.UTF_8)).useLines { lines ->
                        lines.forEach { line ->
                            line.split(' ').forEach { token ->
                                val w = token.trim()
                                if (w.length >= 2) {
                                    val lower = w.lowercase()
                                    if (dictSet.add(lower)) {
                                        grouped.getOrPut(lower[0]) { mutableListOf() }.add(w)
                                        byLen.getOrPut(w.length) { mutableListOf() }.add(w)
                                        if (wordRank < 1400) {
                                            hiByLen.getOrPut(w.length) { mutableListOf() }.add(w)
                                        }
                                        wordRank++
                                    }
                                }
                            }
                        }
                    }
                }
            }
            grouped.forEach { (k, v) -> prefixBuckets[k] = v }
            byLen.forEach { (k, v) -> wordsByLength[k] = v }
            hiByLen.forEach { (k, v) -> highFreqByLength[k] = v }
        } catch (_: Exception) {
        }
    }

    /**
     * Streams the GZIP-compressed 11,300+ Vietnamese & English phrase corpus off-thread
     * into O(1) static Bigram & Trigram lookup tables for next-word prediction and
     * SmartCorrect missed-space splitting.
     */
    private fun loadCompressedPhrases() {
        try {
            val biTemp = HashMap<String, LinkedHashSet<String>>()
            val triTemp = HashMap<String, LinkedHashSet<String>>()

            appContext.resources.openRawResource(R.raw.vi_phrases).use { rawStream ->
                GZIPInputStream(rawStream).use { gzStream ->
                    BufferedReader(InputStreamReader(gzStream, Charsets.UTF_8)).useLines { lines ->
                        lines.forEach { rawLine ->
                            val clean = rawLine.trim()
                            if (clean.isEmpty()) return@forEach
                            val toks = clean.split(' ')
                            if (toks.size < 2) return@forEach
                            for (i in 0 until toks.size) {
                                val tLower = toks[i].lowercase()
                                if (tLower.length >= 2) dictSet.add(tLower)
                            }
                            for (i in 0 until toks.size - 1) {
                                val w1 = toks[i].lowercase()
                                val w2 = toks[i + 1]
                                val w2Lower = w2.lowercase()
                                staticBigramSet.add("$w1 $w2Lower")
                                val set = biTemp.getOrPut(w1) { LinkedHashSet() }
                                if (set.size < 10) set.add(w2)
                            }
                            for (i in 0 until toks.size - 2) {
                                val key = "${toks[i].lowercase()} ${toks[i + 1].lowercase()}"
                                val w3 = toks[i + 2]
                                val set = triTemp.getOrPut(key) { LinkedHashSet() }
                                if (set.size < 6) set.add(w3)
                            }
                        }
                    }
                }
            }
            biTemp.forEach { (k, v) -> staticBigrams[k] = v.toList() }
            triTemp.forEach { (k, v) -> staticTrigrams[k] = v.toList() }
        } catch (_: Exception) {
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
            }
        }
    }

    fun learnSequence(prev2: String, prev1: String, word: String) {
        if (!prefs.smartLearningEnabled) return
        val tokens = word.trim().split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return

        var curP2 = prev2
        var curP1 = prev1
        for (tok in tokens) {
            learnSingleToken(curP2, curP1, tok)
            curP2 = curP1
            curP1 = tok
        }
    }

    private fun learnSingleToken(prev2: String, prev1: String, word: String) {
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

    fun isKnownWord(word: String): Boolean {
        val lower = word.lowercase()
        if (dictSet.contains(lower)) return true
        synchronized(lock) {
            return (unigrams[lower] ?: 0) >= 2
        }
    }

    private fun isKnownBigram(a: String, b: String): Boolean {
        val la = a.lowercase()
        val lb = b.lowercase()
        if (staticBigramSet.contains("$la $lb")) return true
        if (builtinBigrams[la]?.any { it.equals(lb, ignoreCase = true) } == true) return true
        synchronized(lock) {
            return (bigrams[la]?.get(lb) ?: 0) > 0
        }
    }

    fun suggestNext(prev2: String, prev1: String, limit: Int = 3): SuggestionResult {
        val p1 = sanitizeWord(prev1) ?: return SuggestionResult(emptyList())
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

        if (results.size < limit && p2 != null) {
            staticTrigrams["$p2 $p1"]?.forEach {
                if (results.size < limit) results.add(it)
            }
        }
        if (results.size < limit) {
            staticBigrams[p1]?.forEach {
                if (results.size < limit) results.add(it)
            }
        }
        if (results.size < limit) {
            builtinBigrams[p1]?.forEach {
                if (results.size < limit) results.add(it)
            }
        }
        return SuggestionResult(results.take(limit))
    }

    fun suggestWithAutocorrect(prefix: String, prev2: String = "", prev1: String = ""): SuggestionResult {
        if (prefix.isBlank()) return SuggestionResult(emptyList())
        val lower = prefix.lowercase()
        val isCapitalized = prefix[0].isUpperCase()
        val p1 = sanitizeWord(prev1)
        val p2 = sanitizeWord(prev2)
        val prefixMatches = LinkedHashSet<String>()

        synchronized(lock) {
            if (p2 != null && p1 != null) {
                trigrams["$p2 $p1"]?.entries
                    ?.asSequence()
                    ?.filter { it.key.startsWith(lower) && it.key != lower }
                    ?.sortedByDescending { it.value }
                    ?.take(3)
                    ?.forEach { prefixMatches.add(applyCase(it.key, isCapitalized)) }
            }
            if (prefixMatches.size < 3 && p1 != null) {
                bigrams[p1]?.entries
                    ?.asSequence()
                    ?.filter { it.key.startsWith(lower) && it.key != lower }
                    ?.sortedByDescending { it.value }
                    ?.take(3)
                    ?.forEach { prefixMatches.add(applyCase(it.key, isCapitalized)) }
            }
            if (prefixMatches.size < 3) {
                unigrams.entries
                    .asSequence()
                    .filter { it.key.startsWith(lower) && it.key != lower }
                    .sortedByDescending { it.value }
                    .take(3)
                    .forEach { prefixMatches.add(applyCase(it.key, isCapitalized)) }
            }
        }

        if (prefixMatches.size < 3 && p2 != null && p1 != null) {
            staticTrigrams["$p2 $p1"]?.forEach { cand ->
                val cLower = cand.lowercase()
                if (cLower.startsWith(lower) && cLower != lower && prefixMatches.size < 3) {
                    prefixMatches.add(applyCase(cand, isCapitalized))
                }
            }
        }
        if (prefixMatches.size < 3 && p1 != null) {
            staticBigrams[p1]?.forEach { cand ->
                val cLower = cand.lowercase()
                if (cLower.startsWith(lower) && cLower != lower && prefixMatches.size < 3) {
                    prefixMatches.add(applyCase(cand, isCapitalized))
                }
            }
        }

        if (prefixMatches.size < 3) {
            val bucket = prefixBuckets[lower[0]]
            if (bucket != null) {
                for (word in bucket) {
                    val wLower = word.lowercase()
                    if (wLower.startsWith(lower) && wLower != lower) {
                        prefixMatches.add(applyCase(word, isCapitalized))
                        if (prefixMatches.size >= 3) break
                    }
                }
            }
        }

        if (prefix.length >= 3 && !isKnownWord(prefix)) {
            val splitCandidate = SmartCorrector.findBestSplitMatch(
                prefix,
                highFreqByLength,
                ::isKnownBigram
            )
            val fuzzyCandidates = SmartCorrector.findBestSingleMatches(prefix, wordsByLength, limit = 2)

            val bestFuzzy = fuzzyCandidates.firstOrNull()
            val primaryCorrection: String? = when {
                splitCandidate != null && (bestFuzzy == null || splitCandidate.cost <= bestFuzzy.cost + 0.35f) ->
                    applyCase(splitCandidate.word, isCapitalized)
                bestFuzzy != null ->
                    applyCase(bestFuzzy.word, isCapitalized)
                else -> null
            }

            if (primaryCorrection != null) {
                val secondary = mutableListOf<String>()
                if (bestFuzzy != null && applyCase(bestFuzzy.word, isCapitalized) != primaryCorrection) {
                    secondary.add(applyCase(bestFuzzy.word, isCapitalized))
                }
                fuzzyCandidates.drop(1).forEach {
                    val w = applyCase(it.word, isCapitalized)
                    if (w != primaryCorrection && w !in secondary) secondary.add(w)
                }
                prefixMatches.forEach {
                    if (it != primaryCorrection && it !in secondary) secondary.add(it)
                }

                val slots = mutableListOf(prefix, primaryCorrection)
                if (secondary.isNotEmpty()) slots.add(secondary.first())

                return SuggestionResult(
                    slots = slots,
                    autoCorrectWord = if (prefs.autoCorrectEnabled) primaryCorrection else null,
                    highlightIndex = 1
                )
            }
        }

        return SuggestionResult(slots = prefixMatches.take(3))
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
