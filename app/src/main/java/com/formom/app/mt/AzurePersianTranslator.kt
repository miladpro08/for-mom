package com.formom.app.mt

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Azure AI Translator: detected source language (or supplied locale) -> Persian. */
class AzurePersianTranslator(
    private val subscriptionKey: String,
    private val region: String
) {
    init {
        require(subscriptionKey.isNotBlank()) { "Azure Translator key is not configured." }
        require(region.matches(Regex("[a-z0-9-]{2,32}"))) { "Azure region is invalid." }
    }

    fun translate(text: String, sourceLanguage: String = ""): String =
        translateBatch(listOf(text), sourceLanguage).first()

    /** Batch caption translation cuts network round-trips and keeps YouTube preparation responsive. */
    fun translateBatch(texts: List<String>, sourceLanguage: String = ""): List<String> {
        require(texts.isNotEmpty() && texts.size <= 100) { "Azure accepts between 1 and 100 text items per request." }
        val cleanTexts = texts.map { it.trim() }
        require(cleanTexts.all { it.isNotEmpty() }) { "Transcript items cannot be empty." }

        val url = buildUrl(sourceLanguage)
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Ocp-Apim-Subscription-Key", subscriptionKey)
            setRequestProperty("Ocp-Apim-Subscription-Region", region)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val body = JSONArray().apply {
                cleanTexts.forEach { put(JSONObject().put("Text", it)) }
            }.toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Azure translation failed ($code): ${errorDetail(response)}")
            }
            val results = JSONArray(response)
            if (results.length() != cleanTexts.size) {
                throw IllegalStateException("Azure returned ${results.length()} translations for ${cleanTexts.size} caption items.")
            }
            return List(results.length()) { index ->
                results.getJSONObject(index)
                    .getJSONArray("translations")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()
            }
        } finally {
            connection.disconnect()
        }
    }

    internal fun buildUrl(sourceLanguage: String): String {
        val rawSource = sourceLanguage.substringBefore('-').lowercase()
        val source = when (rawSource) {
            "zh" -> "zh-Hans"
            "iw" -> "he"
            "in" -> "id"
            "jw" -> "jv"
            else -> rawSource
        }
        val suffix = if (source.matches(Regex("[a-z]{2,3}(-[A-Za-z]+)?")) && source !in setOf("und", "auto", "fa")) {
            "&from=" + URLEncoder.encode(source, "UTF-8")
        } else {
            ""
        }
        return "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to=fa" + suffix
    }

    private fun errorDetail(body: String): String = runCatching {
        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
    }.getOrDefault("").ifBlank { "check the Azure key, region, resource and network" }
}
