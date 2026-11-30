package com.liteboard.ime

object VietnameseEngine {

    private val VOWEL_TABLE = arrayOf(
        charArrayOf('a', 'á', 'à', 'ả', 'ã', 'ạ'),
        charArrayOf('ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ'),
        charArrayOf('â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ'),
        charArrayOf('e', 'é', 'è', 'ẻ', 'ẽ', 'ẹ'),
        charArrayOf('ê', 'ế', 'ề', 'ể', 'ễ', 'ệ'),
        charArrayOf('i', 'í', 'ì', 'ỉ', 'ĩ', 'ị'),
        charArrayOf('o', 'ó', 'ò', 'ỏ', 'õ', 'ọ'),
        charArrayOf('ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ'),
        charArrayOf('ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ'),
        charArrayOf('u', 'ú', 'ù', 'ủ', 'ũ', 'ụ'),
        charArrayOf('ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự'),
        charArrayOf('y', 'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ')
    )

    private data class VowelInfo(val row: Int, val tone: Int, val isUpper: Boolean)

    private fun parseVowel(ch: Char): VowelInfo? {
        val isUpper = ch.isUpperCase()
        val lower = ch.lowercaseChar()
        for (r in VOWEL_TABLE.indices) {
            for (t in 0..5) {
                if (VOWEL_TABLE[r][t] == lower) {
                    return VowelInfo(r, t, isUpper)
                }
            }
        }
        return null
    }

    private fun makeVowel(row: Int, tone: Int, isUpper: Boolean): Char {
        val c = VOWEL_TABLE[row][tone]
        return if (isUpper) c.uppercaseChar() else c
    }

    fun processChar(word: String, inputChar: Char, mode: VietnameseMode): String {
        if (mode == VietnameseMode.OFF || word.isEmpty()) {
            return word + inputChar
        }

        val lower = inputChar.lowercaseChar()

        if (mode == VietnameseMode.TELEX) {
            return when (lower) {
                's' -> applyTone(word, 1, inputChar)
                'f' -> applyTone(word, 2, inputChar)
                'r' -> applyTone(word, 3, inputChar)
                'x' -> applyTone(word, 4, inputChar)
                'j' -> applyTone(word, 5, inputChar)
                'z' -> removeTone(word, inputChar)
                'a' -> applyCircumflex(word, baseRow = 0, targetRow = 2, rawChar = inputChar)
                'e' -> applyCircumflex(word, baseRow = 3, targetRow = 4, rawChar = inputChar)
                'o' -> applyCircumflex(word, baseRow = 6, targetRow = 7, rawChar = inputChar)
                'w' -> applyHornOrBreve(word, inputChar)
                'd' -> applyDStroke(word, inputChar)
                else -> word + inputChar
            }
        }

        if (mode == VietnameseMode.VNI) {
            return when (lower) {
                '1' -> applyTone(word, 1, inputChar)
                '2' -> applyTone(word, 2, inputChar)
                '3' -> applyTone(word, 3, inputChar)
                '4' -> applyTone(word, 4, inputChar)
                '5' -> applyTone(word, 5, inputChar)
                '0' -> removeTone(word, inputChar)
                '6' -> applyVniCircumflex(word, inputChar)
                '7' -> applyVniHorn(word, inputChar)
                '8' -> applyCircumflex(word, baseRow = 0, targetRow = 1, rawChar = inputChar)
                '9' -> applyDStroke(word, inputChar)
                else -> word + inputChar
            }
        }

        return word + inputChar
    }

    private fun applyDStroke(word: String, rawChar: Char): String {
        val chars = word.toCharArray()
        for (i in chars.indices.reversed()) {
            when (chars[i]) {
                'd' -> { chars[i] = 'đ'; return String(chars) }
                'D' -> { chars[i] = 'Đ'; return String(chars) }
                'đ' -> { chars[i] = 'd'; return String(chars) + rawChar }
                'Đ' -> { chars[i] = 'D'; return String(chars) + rawChar }
            }
        }
        return word + rawChar
    }

    private fun applyCircumflex(word: String, baseRow: Int, targetRow: Int, rawChar: Char): String {
        val chars = word.toCharArray()
        for (i in chars.indices.reversed()) {
            val info = parseVowel(chars[i]) ?: continue
            if (info.row == baseRow) {
                chars[i] = makeVowel(targetRow, info.tone, info.isUpper)
                return String(chars)
            }
            if (info.row == targetRow) {
                chars[i] = makeVowel(baseRow, info.tone, info.isUpper)
                return String(chars) + rawChar
            }
        }
        return word + rawChar
    }

    private fun applyVniCircumflex(word: String, rawChar: Char): String {
        val chars = word.toCharArray()
        for (i in chars.indices.reversed()) {
            val info = parseVowel(chars[i]) ?: continue
            when (info.row) {
                0 -> { chars[i] = makeVowel(2, info.tone, info.isUpper); return String(chars) }
                2 -> { chars[i] = makeVowel(0, info.tone, info.isUpper); return String(chars) + rawChar }
                3 -> { chars[i] = makeVowel(4, info.tone, info.isUpper); return String(chars) }
                4 -> { chars[i] = makeVowel(3, info.tone, info.isUpper); return String(chars) + rawChar }
                6 -> { chars[i] = makeVowel(7, info.tone, info.isUpper); return String(chars) }
                7 -> { chars[i] = makeVowel(6, info.tone, info.isUpper); return String(chars) + rawChar }
            }
        }
        return word + rawChar
    }

    private fun applyVniHorn(word: String, rawChar: Char): String {
        val chars = word.toCharArray()
        val uoIdx = findUoPair(chars)
        if (uoIdx >= 0) {
            val uInfo = parseVowel(chars[uoIdx])!!
            val oInfo = parseVowel(chars[uoIdx + 1])!!
            if (uInfo.row == 9 && oInfo.row == 6) {
                chars[uoIdx] = makeVowel(10, uInfo.tone, uInfo.isUpper)
                chars[uoIdx + 1] = makeVowel(8, oInfo.tone, oInfo.isUpper)
                return String(chars)
            }
            if (uInfo.row == 10 && oInfo.row == 8) {
                chars[uoIdx] = makeVowel(9, uInfo.tone, uInfo.isUpper)
                chars[uoIdx + 1] = makeVowel(6, oInfo.tone, oInfo.isUpper)
                return String(chars) + rawChar
            }
        }
        for (i in chars.indices.reversed()) {
            val info = parseVowel(chars[i]) ?: continue
            when (info.row) {
                6 -> { chars[i] = makeVowel(8, info.tone, info.isUpper); return String(chars) }
                8 -> { chars[i] = makeVowel(6, info.tone, info.isUpper); return String(chars) + rawChar }
                9 -> { chars[i] = makeVowel(10, info.tone, info.isUpper); return String(chars) }
                10 -> { chars[i] = makeVowel(9, info.tone, info.isUpper); return String(chars) + rawChar }
            }
        }
        return word + rawChar
    }

    private fun applyHornOrBreve(word: String, rawChar: Char): String {
        val chars = word.toCharArray()

        val uoIdx = findUoPair(chars)
        if (uoIdx >= 0) {
            val uInfo = parseVowel(chars[uoIdx])!!
            val oInfo = parseVowel(chars[uoIdx + 1])!!
            if (uInfo.row == 9 && oInfo.row == 6) {
                chars[uoIdx] = makeVowel(10, uInfo.tone, uInfo.isUpper)
                chars[uoIdx + 1] = makeVowel(8, oInfo.tone, oInfo.isUpper)
                return String(chars)
            }
            if (uInfo.row == 10 && oInfo.row == 8) {
                chars[uoIdx] = makeVowel(9, uInfo.tone, uInfo.isUpper)
                chars[uoIdx + 1] = makeVowel(6, oInfo.tone, oInfo.isUpper)
                return String(chars) + rawChar
            }
        }

        val uaIdx = findUaPairNotAfterQ(chars)
        if (uaIdx >= 0) {
            val uInfo = parseVowel(chars[uaIdx])!!
            val aInfo = parseVowel(chars[uaIdx + 1])!!
            if (uInfo.row == 9) {
                val carryTone = if (uInfo.tone != 0) uInfo.tone else aInfo.tone
                chars[uaIdx] = makeVowel(10, carryTone, uInfo.isUpper)
                if (aInfo.tone != 0) {
                    chars[uaIdx + 1] = makeVowel(aInfo.row, 0, aInfo.isUpper)
                }
                return String(chars)
            }
            if (uInfo.row == 10) {
                chars[uaIdx] = makeVowel(9, uInfo.tone, uInfo.isUpper)
                return String(chars) + rawChar
            }
        }

        for (i in chars.indices.reversed()) {
            val info = parseVowel(chars[i]) ?: continue
            when (info.row) {
                0 -> { chars[i] = makeVowel(1, info.tone, info.isUpper); return String(chars) }
                1 -> { chars[i] = makeVowel(0, info.tone, info.isUpper); return String(chars) + rawChar }
                6 -> { chars[i] = makeVowel(8, info.tone, info.isUpper); return String(chars) }
                8 -> { chars[i] = makeVowel(6, info.tone, info.isUpper); return String(chars) + rawChar }
                9 -> { chars[i] = makeVowel(10, info.tone, info.isUpper); return String(chars) }
                10 -> { chars[i] = makeVowel(9, info.tone, info.isUpper); return String(chars) + rawChar }
            }
        }
        return word + rawChar
    }

    private fun findUoPair(chars: CharArray): Int {
        for (i in 0 until chars.size - 1) {
            val first = parseVowel(chars[i]) ?: continue
            val second = parseVowel(chars[i + 1]) ?: continue
            val isU = first.row == 9 || first.row == 10
            val isO = second.row == 6 || second.row == 8
            if (isU && isO) return i
        }
        return -1
    }

    private fun findUaPairNotAfterQ(chars: CharArray): Int {
        for (i in 0 until chars.size - 1) {
            if (i > 0 && chars[i - 1].lowercaseChar() == 'q') continue
            val first = parseVowel(chars[i]) ?: continue
            val second = parseVowel(chars[i + 1]) ?: continue
            val isU = first.row == 9 || first.row == 10
            val isA = second.row == 0
            if (isU && isA) return i
        }
        return -1
    }

    private fun findToneTargetIndex(chars: CharArray): Int {
        val vowelIndices = mutableListOf<Int>()
        for (i in chars.indices) {
            if (parseVowel(chars[i]) != null) {
                val lower = chars[i].lowercaseChar()
                val prevLower = if (i > 0) chars[i - 1].lowercaseChar() else ' '
                val hasNextVowel = i + 1 < chars.size && parseVowel(chars[i + 1]) != null
                if ((lower == 'u' && prevLower == 'q' && hasNextVowel) ||
                    (lower == 'i' && prevLower == 'g' && hasNextVowel)
                ) {
                    continue
                }
                vowelIndices.add(i)
            }
        }
        if (vowelIndices.isEmpty()) return -1
        if (vowelIndices.size == 1) return vowelIndices[0]

        val priorityRows = setOf(1, 2, 4, 7, 8, 10)
        for (idx in vowelIndices.reversed()) {
            val info = parseVowel(chars[idx]) ?: continue
            if (info.row in priorityRows) return idx
        }

        val lastVowelIdx = vowelIndices.last()
        val hasTrailingConsonant = lastVowelIdx < chars.size - 1
        return if (vowelIndices.size == 2 && !hasTrailingConsonant) {
            val first = parseVowel(chars[vowelIndices[0]])?.row
            val second = parseVowel(chars[vowelIndices[1]])?.row
            if ((first == 6 && (second == 0 || second == 3)) || (first == 9 && second == 11)) {
                vowelIndices[1]
            } else {
                vowelIndices[0]
            }
        } else {
            vowelIndices[1]
        }
    }

    private fun applyTone(word: String, tone: Int, rawChar: Char): String {
        val chars = word.toCharArray()
        val targetIdx = findToneTargetIndex(chars)
        if (targetIdx < 0) return word + rawChar

        var existingTone = 0
        for (i in chars.indices) {
            val info = parseVowel(chars[i]) ?: continue
            if (info.tone != 0) {
                existingTone = info.tone
                chars[i] = makeVowel(info.row, 0, info.isUpper)
            }
        }

        if (existingTone == tone) {
            return String(chars) + rawChar
        }

        val targetInfo = parseVowel(chars[targetIdx]) ?: return word + rawChar
        chars[targetIdx] = makeVowel(targetInfo.row, tone, targetInfo.isUpper)
        return String(chars)
    }

    private fun removeTone(word: String, rawChar: Char): String {
        val chars = word.toCharArray()
        var changed = false
        for (i in chars.indices) {
            val info = parseVowel(chars[i]) ?: continue
            if (info.tone != 0) {
                chars[i] = makeVowel(info.row, 0, info.isUpper)
                changed = true
            }
        }
        return if (changed) String(chars) else word + rawChar
    }
}
