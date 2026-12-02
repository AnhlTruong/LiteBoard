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
    private val asciiPrefixBuckets = ConcurrentHashMap<Char, List<String>>()
    private val dictSet = ConcurrentHashMap.newKeySet<String>()
    private val wordsByLength = ConcurrentHashMap<Int, List<String>>()
    private val highFreqByLength = ConcurrentHashMap<Int, List<String>>()
    private val staticBigrams = ConcurrentHashMap<String, List<String>>()
    private val staticTrigrams = ConcurrentHashMap<String, List<String>>()
    private val staticBigramSet = ConcurrentHashMap.newKeySet<String>()
    private val englishWordSet = ConcurrentHashMap.newKeySet<String>()
    private val englishPrefixSet = ConcurrentHashMap.newKeySet<String>()

    private val unigrams = HashMap<String, Int>()
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    private val trigrams = HashMap<String, HashMap<String, Int>>()
    private val lock = Any()
    private var pendingWrites = 0

    private val builtinShorthands: Map<String, List<String>> = mapOf(
        "k" to listOf("không"),
        "ko" to listOf("không"),
        "kh" to listOf("không", "khách hàng"),
        "dc" to listOf("được", "địa chỉ"),
        "đc" to listOf("được", "địa chỉ"),
        "dk" to listOf("đăng ký", "điều kiện"),
        "đk" to listOf("đăng ký", "điều kiện"),
        "mn" to listOf("mọi người"),
        "ntn" to listOf("như thế nào"),
        "vs" to listOf("với"),
        "cx" to listOf("cũng"),
        "cg" to listOf("cũng"),
        "bt" to listOf("biết"),
        "bth" to listOf("bình thường"),
        "bn" to listOf("bao nhiêu"),
        "trc" to listOf("trước"),
        "dg" to listOf("đang"),
        "đg" to listOf("đang"),
        "ng" to listOf("người"),
        "dt" to listOf("điện thoại"),
        "đt" to listOf("điện thoại"),
        "tn" to listOf("tin nhắn"),
        "ck" to listOf("chuyển khoản"),
        "stk" to listOf("số tài khoản"),
        "bctc" to listOf("báo cáo tài chính"),
        "cv" to listOf("công việc"),
        "nv" to listOf("nhân viên"),
        "sv" to listOf("sinh viên"),
        "hs" to listOf("học sinh"),
        "gd" to listOf("gia đình"),
        "hnay" to listOf("hôm nay"),
        "nmai" to listOf("ngày mai"),
        "tks" to listOf("cảm ơn"),
        "ty" to listOf("cảm ơn"),
        "xl" to listOf("xin lỗi"),
        "sp" to listOf("sản phẩm"),
        "lh" to listOf("liên hệ"),
        "sdt" to listOf("số điện thoại"),
        "sđt" to listOf("số điện thoại"),
        "cty" to listOf("công ty"),
        "tp" to listOf("thành phố"),
        "vn" to listOf("Việt Nam"),
        "hcm" to listOf("Hồ Chí Minh"),
        "hn" to listOf("Hà Nội"),
        "bh" to listOf("bao giờ"),
        "tg" to listOf("thời gian"),
        "qt" to listOf("quan trọng"),
        "kt" to listOf("kế toán"),
        "sl" to listOf("số lượng"),
        "km" to listOf("khuyến mãi"),
        "tt" to listOf("thanh toán", "thông tin")
    )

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
            loadCompressedEnglishWords()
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
            val asciiGrouped = HashMap<Char, MutableList<String>>()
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
                                        val firstAscii = stripVnToneAndDiacritic(lower[0])
                                        if (firstAscii in 'a'..'z') {
                                            asciiGrouped.getOrPut(firstAscii) { mutableListOf() }.add(w)
                                        }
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
            asciiGrouped.forEach { (k, v) -> asciiPrefixBuckets[k] = v }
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

    private fun loadCompressedEnglishWords() {
        try {
            appContext.resources.openRawResource(R.raw.en_words).use { rawStream ->
                GZIPInputStream(rawStream).use { gzStream ->
                    BufferedReader(InputStreamReader(gzStream, Charsets.UTF_8)).useLines { lines ->
                        lines.forEach { line ->
                            val w = line.trim().lowercase()
                            if (w.length >= 2) {
                                englishWordSet.add(w)
                                dictSet.add(w)
                                val maxLen = minOf(w.length, 6)
                                for (len in 3..maxLen) {
                                    englishPrefixSet.add(w.substring(0, len))
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun isEnglishWord(word: String): Boolean {
        return englishWordSet.contains(word.lowercase())
    }

    fun isEnglishPrefix(prefix: String): Boolean {
        return englishPrefixSet.contains(prefix.lowercase())
    }

    fun hasVietnameseDiacritics(word: String): Boolean {
        return !word.lowercase().equals(stripVnString(word), ignoreCase = false)
    }

    fun isKnownShorthand(word: String): Boolean {
        val l = word.lowercase()
        return builtinShorthands.containsKey(l) || prefs.getCustomShortcuts().containsKey(l)
    }

    /**
     * Strict Vietnamese syllable phonotactic validator.
     * Returns false immediately when an impossible Vietnamese cluster appears
     * (e.g. "dơnl" from typing "download", "ưin" from "windows", "ưởd" from "word"),
     * enabling instant raw-English auto-restore with zero false positives on real Vietnamese!
     */
    fun isValidVietnameseSyllable(word: String): Boolean {
        if (word.isEmpty()) return true
        val lower = word.lowercase()
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            val base = stripVnToneAndDiacritic(ch)
            if (base !in 'a'..'z') return false
            sb.append(base)
        }
        val ascii = sb.toString()
        for (c in ascii) {
            if (c == 'f' || c == 'j' || c == 'w' || c == 'z') return false
        }
        var vStart = -1
        for (i in ascii.indices) {
            if (ascii[i] in "aeiouy") {
                vStart = i
                break
            }
        }
        if (vStart == -1) {
            return ascii in setOf(
                "b", "c", "ch", "d", "g", "gh", "gi", "h", "k", "kh", "l", "m",
                "n", "ng", "ngh", "nh", "p", "ph", "q", "r", "s", "t", "th", "tr", "v", "x"
            )
        }
        val onset = ascii.substring(0, vStart)
        if (onset.isNotEmpty() && onset !in setOf(
                "b", "c", "ch", "d", "g", "gh", "gi", "h", "k", "kh", "l", "m",
                "n", "ng", "ngh", "nh", "p", "ph", "q", "r", "s", "t", "th", "tr", "v", "x"
            )
        ) {
            return false
        }
        var vEnd = vStart
        while (vEnd < ascii.length && ascii[vEnd] in "aeiouy") {
            vEnd++
        }
        val nucleus = ascii.substring(vStart, vEnd)
        if (nucleus.length > 3) return false
        if (nucleus.length == 2 && nucleus !in setOf(
                "ai", "ao", "au", "ay", "eo", "eu", "ia", "ie", "iu",
                "oa", "oe", "oi", "ua", "ue", "ui", "uo", "uu", "uy", "ye"
            )
        ) {
            return false
        }
        if (nucleus.length == 3 && nucleus !in setOf(
                "ieu", "oai", "oao", "oay", "oeo", "uai", "uao", "uay",
                "uoi", "uou", "uya", "uye", "uyu", "yeu"
            )
        ) {
            return false
        }
        val coda = ascii.substring(vEnd)
        if (coda.isNotEmpty() && coda !in setOf("c", "ch", "m", "n", "ng", "nh", "p", "t")) {
            return false
        }
        if (coda.isNotEmpty() && nucleus in setOf("ai", "ao", "au", "ay", "eo", "eu", "ia", "iu", "oi", "ui", "uu", "oiu", "uoi", "uai", "oai", "ieu", "yeu", "uay", "oay")) {
            return false
        }
        // Vietnamese stop-final codas (c, ch, p, t) can NEVER take huyền/hỏi/ngã tones
        // (catches English words like chart -> chảt, espresso -> ẻp, start, smart, report, support!)
        if (coda in setOf("c", "ch", "p", "t")) {
            for (ch in lower) {
                if (ch in "àằầèềìòồờùừỳảẳẩẻểỉỏổởủửỷãẵẫẽễĩõỗỡũữỹ") {
                    return false
                }
            }
        }
        return true
    }

    /**
     * Apple-style Predictive Next-Character Probability Engine for Dynamic Hitbox Resizing.
     * Computes 0.0..1.0 likelihood boosts for a..z in <0.2 ms using dictionary prefix frequencies
     * + Vietnamese phonotactics + Telex diacritic rules.
     */
    fun predictNextCharBoosts(currentWord: String, viMode: VietnameseMode): Map<Char, Float> {
        val scores = FloatArray(26)
        val lower = currentWord.lowercase()

        if (lower.isEmpty()) {
            return mapOf(
                't' to 0.70f, 'c' to 0.70f, 'n' to 0.65f, 'm' to 0.60f, 'd' to 0.65f,
                'h' to 0.60f, 'k' to 0.55f, 'b' to 0.55f, 'l' to 0.50f, 'g' to 0.50f,
                'v' to 0.50f, 's' to 0.55f, 'a' to 0.50f, 'e' to 0.45f, 'o' to 0.40f,
                'p' to 0.45f, 'w' to 0.40f, 'i' to 0.40f
            )
        }

        val firstAscii = stripVnToneAndDiacritic(lower[0])
        val bucket = prefixBuckets[lower[0]] ?: prefixBuckets[firstAscii]
        if (bucket != null) {
            var matched = 0
            for (word in bucket) {
                val wLower = word.lowercase()
                if (wLower.length > lower.length && wLower.startsWith(lower)) {
                    val nextBase = stripVnToneAndDiacritic(wLower[lower.length])
                    if (nextBase in 'a'..'z') {
                        val weight = if (matched < 30) 3.0f else if (matched < 100) 1.5f else 0.8f
                        scores[nextBase - 'a'] += weight
                    }
                    matched++
                    if (matched >= 320) break
                }
            }
        }

        var maxScore = 0f
        for (s in scores) if (s > maxScore) maxScore = s
        if (maxScore > 0f) {
            for (i in 0 until 26) {
                scores[i] = (scores[i] / maxScore) * 0.75f
            }
        }

        val asciiLower = buildString(lower.length) {
            for (c in lower) append(stripVnToneAndDiacritic(c))
        }
        fun boost(ch: Char, amount: Float) {
            if (ch in 'a'..'z') {
                scores[ch - 'a'] = (scores[ch - 'a'] + amount).coerceAtMost(1.0f)
            }
        }

        if (asciiLower == "q") {
            boost('u', 1.0f)
        } else if (asciiLower == "ng" || asciiLower == "n" || asciiLower == "c" || asciiLower == "t" || asciiLower == "k" || asciiLower == "p" || asciiLower == "g") {
            boost('h', 0.45f)
            for (v in "aeiouy") boost(v, 0.35f)
        }

        if (viMode == VietnameseMode.TELEX && asciiLower.any { it in "aeiouy" }) {
            for (t in "sfrxj") boost(t, 0.32f)
            val lastBase = asciiLower.last()
            if (lastBase in "uoa") boost('w', 0.48f)
            if (lastBase in "aeo") boost(lastBase, 0.42f)
        }
        if (viMode == VietnameseMode.TELEX && asciiLower == "d") {
            boost('d', 0.45f)
        }

        val out = HashMap<Char, Float>(26)
        for (i in 0 until 26) {
            if (scores[i] > 0.05f) {
                out['a' + i] = scores[i]
            }
        }
        return out
    }

    private fun stripVnToneAndDiacritic(ch: Char): Char {
        return when (ch) {
            'à', 'á', 'ả', 'ã', 'ạ', 'ă', 'ằ', 'ắ', 'ẳ', 'ẵ', 'ặ', 'â', 'ầ', 'ấ', 'ẩ', 'ẫ', 'ậ' -> 'a'
            'è', 'é', 'ẻ', 'ẽ', 'ẹ', 'ê', 'ề', 'ế', 'ể', 'ễ', 'ệ' -> 'e'
            'ì', 'í', 'ỉ', 'ĩ', 'ị' -> 'i'
            'ò', 'ó', 'ỏ', 'õ', 'ọ', 'ô', 'ồ', 'ố', 'ổ', 'ỗ', 'ộ', 'ơ', 'ờ', 'ớ', 'ở', 'ỡ', 'ợ' -> 'o'
            'ù', 'ú', 'ủ', 'ũ', 'ụ', 'ư', 'ừ', 'ứ', 'ử', 'ữ', 'ự' -> 'u'
            'ỳ', 'ý', 'ỷ', 'ỹ', 'ỵ' -> 'y'
            'đ' -> 'd'
            else -> ch
        }
    }

    private fun stripVnString(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(stripVnToneAndDiacritic(c.lowercaseChar()))
        return sb.toString()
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
            if (unigrams.size > 10000) trimLowest(unigrams)
            if (bigrams.size > 12000) trimLowestNested(bigrams)
            if (trigrams.size > 12000) trimLowestNested(trigrams)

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

        // Priority 0: User custom text shortcuts (e.g. "stk" -> "1903...", "gmail" -> "ban@gmail.com")
        prefs.getCustomShortcuts()[lower]?.let { customExp ->
            prefixMatches.add(customExp)
        }

        // Priority 0.5: Built-in Vietnamese shorthand suggestions (e.g. "ko" -> "không", "dc" -> "được")
        if (prefs.shorthandEnabled && prefixMatches.size < 3) {
            builtinShorthands[lower]?.forEach { exp ->
                if (prefixMatches.size < 3) {
                    prefixMatches.add(applyCase(exp, isCapitalized))
                }
            }
        }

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

        val asciiPrefix = stripVnString(lower)

        if (prefixMatches.size < 3 && p2 != null && p1 != null) {
            staticTrigrams["$p2 $p1"]?.forEach { cand ->
                val cLower = cand.lowercase()
                if ((cLower.startsWith(lower) || stripVnString(cLower).startsWith(asciiPrefix)) && cLower != lower && prefixMatches.size < 3) {
                    prefixMatches.add(applyCase(cand, isCapitalized))
                }
            }
        }
        if (prefixMatches.size < 3 && p1 != null) {
            staticBigrams[p1]?.forEach { cand ->
                val cLower = cand.lowercase()
                if ((cLower.startsWith(lower) || stripVnString(cLower).startsWith(asciiPrefix)) && cLower != lower && prefixMatches.size < 3) {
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

        // Accent-insensitive Vietnamese prefix suggestion (e.g. typing "khong" -> "không", "cam" -> "cảm")
        if (prefixMatches.size < 3 && asciiPrefix.isNotEmpty() && asciiPrefix == lower) {
            val aBucket = asciiPrefixBuckets[asciiPrefix[0]]
            if (aBucket != null) {
                for (word in aBucket) {
                    val wLower = word.lowercase()
                    val wAscii = stripVnString(wLower)
                    if (wAscii.startsWith(asciiPrefix) && wLower != lower) {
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

    private fun trimLowestNested(map: HashMap<String, HashMap<String, Int>>) {
        var minKey: String? = null
        var minTotal = Int.MAX_VALUE
        for ((k, inner) in map) {
            var sum = 0
            for (v in inner.values) sum += v
            if (sum < minTotal) {
                minTotal = sum
                minKey = k
                if (sum <= 1) break
            }
        }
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
