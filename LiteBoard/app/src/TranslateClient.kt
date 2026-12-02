package com.liteboard.ime

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class TranslateResult(
    val translated: String? = null,
    val error: String? = null
)

object TranslateClient {

    val SUPPORTED_LANGS: List<Pair<String, String>> = listOf(
        "vi" to "VI",
        "en" to "EN",
        "zh-CN" to "ZH",
        "ja" to "JA",
        "ko" to "KO",
        "fr" to "FR",
        "de" to "DE",
        "th" to "TH"
    )

    fun shortLabel(code: String): String {
        return SUPPORTED_LANGS.firstOrNull { it.first == code }?.second ?: code.uppercase()
    }

    fun nextLang(current: String, avoid: String): String {
        val idx = SUPPORTED_LANGS.indexOfFirst { it.first == current }.coerceAtLeast(0)
        for (step in 1..SUPPORTED_LANGS.size) {
            val cand = SUPPORTED_LANGS[(idx + step) % SUPPORTED_LANGS.size].first
            if (cand != avoid) return cand
        }
        return if (current == "vi") "en" else "vi"
    }

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, String>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > 80
        }
    }

    fun translate(
        rawText: String,
        sourceLang: String,
        targetLang: String,
        email: String = ""
    ): TranslateResult {
        val text = rawText.trim()
        if (text.isEmpty()) return TranslateResult(translated = "")
        if (sourceLang == targetLang) return TranslateResult(translated = text)

        val cacheKey = "$sourceLang|$targetLang|$text"
        synchronized(cacheLock) {
            cache[cacheKey]?.let { return TranslateResult(translated = it) }
        }

        var conn: HttpURLConnection? = null
        return try {
            val encodedQ = URLEncoder.encode(text.take(450), "UTF-8")
            val encodedPair = URLEncoder.encode("$sourceLang|$targetLang", "UTF-8")
            val sb = StringBuilder("https://api.mymemory.translated.net/get?q=")
                .append(encodedQ)
                .append("&langpair=")
                .append(encodedPair)
            val cleanEmail = email.trim()
            if (cleanEmail.contains("@") && cleanEmail.contains(".")) {
                sb.append("&de=").append(URLEncoder.encode(cleanEmail, "UTF-8"))
            }

            conn = (URL(sb.toString()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4500
                readTimeout = 5000
                setRequestProperty("User-Agent", "LiteBoard-IME/2.0")
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) {
                return TranslateResult(error = "Lỗi kết nối ($code)")
            }

            val json = JSONObject(body)
            val status = json.optInt("responseStatus", 200)
            val data = json.optJSONObject("responseData")
            val rawOut = data?.optString("translatedText", "")?.trim().orEmpty()

            if (status == 429 || rawOut.contains("MYMEMORY WARNING", ignoreCase = true)) {
                return TranslateResult(error = "Hết hạn mức dịch hôm nay (nhập email trong Cài đặt để tăng lên 50k ký tự/ngày)")
            }
            if (rawOut.isEmpty()) {
                return TranslateResult(error = "Không có kết quả dịch")
            }

            val decoded = decodeHtmlEntities(rawOut)
            synchronized(cacheLock) {
                cache[cacheKey] = decoded
            }
            TranslateResult(translated = decoded)
        } catch (_: Exception) {
            TranslateResult(error = "Không thể kết nối mạng để dịch")
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeHtmlEntities(s: String): String {
        return s
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
