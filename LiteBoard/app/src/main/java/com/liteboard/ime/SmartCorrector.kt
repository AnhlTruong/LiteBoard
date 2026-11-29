package com.liteboard.ime

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

object SmartCorrector {

    private val QWERTY_POS: Map<Char, Pair<Float, Float>> = mapOf(
        'q' to (0f to 0f), 'w' to (0f to 1f), 'e' to (0f to 2f), 'r' to (0f to 3f), 't' to (0f to 4f),
        'y' to (0f to 5f), 'u' to (0f to 6f), 'i' to (0f to 7f), 'o' to (0f to 8f), 'p' to (0f to 9f),
        'a' to (1f to 0.35f), 's' to (1f to 1.35f), 'd' to (1f to 2.35f), 'f' to (1f to 3.35f),
        'g' to (1f to 4.35f), 'h' to (1f to 5.35f), 'j' to (1f to 6.35f), 'k' to (1f to 7.35f),
        'l' to (1f to 8.35f),
        'z' to (2f to 0.85f), 'x' to (2f to 1.85f), 'c' to (2f to 2.85f), 'v' to (2f to 3.85f),
        'b' to (2f to 4.85f), 'n' to (2f to 5.85f), 'm' to (2f to 6.85f)
    )

    fun baseLatin(c: Char): Char = when (c) {
        'á', 'à', 'ả', 'ã', 'ạ', 'ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ', 'â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ' -> 'a'
        'é', 'è', 'ẻ', 'ẽ', 'ẹ', 'ê', 'ế', 'ề', 'ể', 'ễ', 'ệ' -> 'e'
        'í', 'ì', 'ỉ', 'ĩ', 'ị' -> 'i'
        'ó', 'ò', 'ỏ', 'õ', 'ọ', 'ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ', 'ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ' -> 'o'
        'ú', 'ù', 'ủ', 'ũ', 'ụ', 'ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự' -> 'u'
        'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ' -> 'y'
        'đ' -> 'd'
        else -> c
    }

    private fun subCost(a: Char, b: Char): Float {
        if (a == b) return 0f
        val ba = baseLatin(a)
        val bb = baseLatin(b)
        if (ba == bb) return 0.14f
        val pa = QWERTY_POS[ba] ?: return 1.2f
        val pb = QWERTY_POS[bb] ?: return 1.2f
        val dist = hypot((pa.first - pb.first).toDouble(), (pa.second - pb.second).toDouble()).toFloat()
        return when {
            dist <= 1.25f -> 0.34f
            dist <= 1.75f -> 0.65f
            dist <= 2.35f -> 0.95f
            else -> 1.45f
        }
    }

    fun spatialDistance(typed: String, candidate: String, maxCost: Float = 2.6f): Float {
        val m = typed.length
        val n = candidate.length
        if (abs(m - n) > 2) return maxCost + 1f

        val dp = Array(m + 1) { FloatArray(n + 1) }
        for (i in 0..m) dp[i][0] = i * 0.85f
        for (j in 0..n) dp[0][j] = j * 0.85f

        for (i in 1..m) {
            var rowMin = Float.MAX_VALUE
            val ca = typed[i - 1]
            for (j in 1..n) {
                val cb = candidate[j - 1]
                val sc = subCost(ca, cb)
                var best = min(
                    dp[i - 1][j - 1] + sc,
                    min(dp[i - 1][j] + 0.85f, dp[i][j - 1] + 0.85f)
                )
                if (i > 1 && j > 1 && baseLatin(ca) == baseLatin(candidate[j - 2]) && baseLatin(typed[i - 2]) == baseLatin(cb)) {
                    best = min(best, dp[i - 2][j - 2] + 0.42f)
                }
                dp[i][j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > maxCost) return maxCost + 1f
        }
        return dp[m][n]
    }

    data class CorrectionMatch(val word: String, val cost: Float)

    fun findBestSingleMatches(
        typedRaw: String,
        candidatesByLen: Map<Int, List<String>>,
        limit: Int = 2
    ): List<CorrectionMatch> {
        val typed = typedRaw.lowercase()
        val len = typed.length
        if (len < 2) return emptyList()

        val maxAllowed = when {
            len <= 3 -> 0.85f
            len <= 5 -> 1.55f
            else -> 2.35f
        }

        val scored = mutableListOf<CorrectionMatch>()
        for (targetLen in (len - 1).coerceAtLeast(2)..(len + 1)) {
            val list = candidatesByLen[targetLen] ?: continue
            val scanLimit = min(list.size, 800)
            for (idx in 0 until scanLimit) {
                val cand = list[idx]
                val candLower = cand.lowercase()
                if (candLower == typed) continue
                if (len >= 4 && subCost(typed[0], candLower[0]) > 0.95f && subCost(typed[len - 1], candLower[candLower.length - 1]) > 0.95f) {
                    continue
                }
                val dist = spatialDistance(typed, candLower, maxAllowed)
                if (dist <= maxAllowed) {
                    val freqBias = (idx / 800f) * 0.22f
                    scored.add(CorrectionMatch(cand, dist + freqBias))
                }
            }
        }
        return scored.sortedBy { it.cost }.distinctBy { it.word.lowercase() }.take(limit)
    }

    fun findBestSplitMatch(
        typedRaw: String,
        highFreqByLen: Map<Int, List<String>>,
        isBigram: (String, String) -> Boolean
    ): CorrectionMatch? {
        val typed = typedRaw.lowercase()
        val len = typed.length
        if (len < 5 || len > 18) return null

        var bestPhrase: CorrectionMatch? = null

        for (splitIdx in 2..(len - 2)) {
            val leftPart = typed.substring(0, splitIdx)
            val rightPart = typed.substring(splitIdx)
            if (leftPart.length > 9 || rightPart.length > 10) continue

            val leftMatch = findBestExactOrFuzzy(leftPart, highFreqByLen) ?: continue
            val rightMatch = findBestExactOrFuzzy(rightPart, highFreqByLen) ?: continue

            var totalCost = leftMatch.cost + rightMatch.cost
            if (isBigram(leftMatch.word, rightMatch.word)) {
                totalCost -= 0.45f
            }

            val maxPhraseCost = 0.26f * len
            if (totalCost <= maxPhraseCost) {
                val phrase = "${leftMatch.word} ${rightMatch.word}"
                if (bestPhrase == null || totalCost < bestPhrase.cost) {
                    bestPhrase = CorrectionMatch(phrase, totalCost)
                }
            }
        }
        return bestPhrase
    }

    private fun findBestExactOrFuzzy(
        part: String,
        highFreqByLen: Map<Int, List<String>>
    ): CorrectionMatch? {
        val len = part.length
        val maxCost = when {
            len <= 2 -> 0.40f
            len <= 4 -> 0.80f
            else -> 1.75f
        }
        var best: CorrectionMatch? = null
        val lenRange = if (len <= 3) listOf(len) else listOf(len, len - 1, len + 1)
        for (l in lenRange) {
            val list = highFreqByLen[l] ?: continue
            val cap = min(list.size, 420)
            for (idx in 0 until cap) {
                val cand = list[idx]
                val candLower = cand.lowercase()
                if (candLower == part) return CorrectionMatch(cand, 0f)
                val dist = spatialDistance(part, candLower, maxCost)
                if (dist <= maxCost) {
                    val score = dist + (idx / 500f) * 0.15f
                    if (best == null || score < best.cost) {
                        best = CorrectionMatch(cand, score)
                    }
                }
            }
        }
        return best
    }
}
