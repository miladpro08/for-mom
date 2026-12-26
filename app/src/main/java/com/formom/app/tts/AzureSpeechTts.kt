package com.formom.app.tts

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Azure neural Persian TTS. Returns mono 16 kHz float PCM for AudioPlayer. */
class AzureSpeechTts(
    private val subscriptionKey: String,
    private val region: String,
    private val voiceName: String = "fa-IR-DilaraNeural"
) {
    val sampleRate: Int = 16_000

    init {
        require(subscriptionKey.isNotBlank()) { "Azure Speech key is not configured." }
        require(region.matches(Regex("[a-z0-9-]{2,32}"))) { "Azure region is invalid." }
        require(voiceName in setOf("fa-IR-DilaraNeural", "fa-IR-FaridNeural")) {
            "Unsupported Persian voice."
        }
    }

    fun synthesize(text: String): FloatArray {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "There is no Persian text to synthesize." }
        val ssml = buildSsml(clean)
        val connection = (URL("https://$region.tts.speech.microsoft.com/cognitiveservices/v1")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Ocp-Apim-Subscription-Key", subscriptionKey)
            setRequestProperty("Ocp-Apim-Subscription-Region", region)
            setRequestProperty("Content-Type", "application/ssml+xml")
            setRequestProperty("X-Microsoft-OutputFormat", "raw-16khz-16bit-mono-pcm")
            setRequestProperty("User-Agent", "ForMom-Android")
        }
        try {
            connection.outputStream.use { it.write(ssml.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw IllegalStateException("Azure speech synthesis failed ($code): ${detail.take(240)}")
            }
            val pcm = connection.inputStream.use { it.readBytes() }
            if (pcm.size < 2) throw IllegalStateException("Azure returned an empty speech clip.")
            val count = pcm.size / 2
            return FloatArray(count) { i ->
                val lo = pcm[i * 2].toInt() and 0xff
                val hi = pcm[i * 2 + 1].toInt()
                val unsigned = lo or (hi shl 8)
                val signed = if (unsigned >= 0x8000) unsigned - 0x10000 else unsigned
                signed / 32768.0f
            }
        } finally {
            connection.disconnect()
        }
    }

    internal fun buildSsml(value: String): String =
        """<speak version="1.0" xml:lang="fa-IR"><voice name="$voiceName">${escapeXml(value)}</voice></speak>"""

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
