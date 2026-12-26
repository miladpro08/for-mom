package com.formom.app.mt

import android.text.Html
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online source-language -> Persian translation using Google Cloud Translation v2.
 * The API key is supplied at runtime and must never be committed to the repository.
 */
class GoogleCloudPersianTranslator(private val apiKey: String) {
    init {
        require(apiKey.isNotBlank()) { "Google Cloud Translation API key is not configured." }
    }

    fun translate(text: String, sourceLanguage: String): String {
        val input = text.trim()
        require(input.isNotEmpty()) { "There is no transcript text to translate." }
        val payload = buildPayload(input, sourceLanguage)

        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val connection = (URL("https://translation.googleapis.com/language/translate/v2?key=$encodedKey")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching {
                    JSONObject(response).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw IllegalStateException("Online translation failed ($code): ${detail.ifBlank { "check API key, billing and network" }}")
            }
            val translated = JSONObject(response)
                .getJSONObject("data")
                .getJSONArray("translations")
                .getJSONObject(0)
                .getString("translatedText")
            return Html.fromHtml(translated, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal fun buildPayload(text: String, sourceLanguage: String): JSONObject {
            val rawLanguage = sourceLanguage.substringBefore('-').lowercase()
            val language = when (rawLanguage) {
                "zh" -> "zh-CN"
                "iw" -> "he"
                "in" -> "id"
                "jw" -> "jv"
                else -> rawLanguage
            }
            val payload = JSONObject()
                .put("q", text.trim())
                .put("target", "fa")
                .put("format", "text")
            if (language.matches(Regex("[a-z]{2,3}(-[A-Z]{2})?")) && language != "und" && language != "auto") {
                payload.put("source", language)
            }
            return payload
        }
    }
}
