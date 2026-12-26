package com.formom.app.pipeline

import android.os.SystemClock
import kotlin.math.sqrt
import kotlin.math.floor
import kotlin.math.roundToInt

data class SegmentResult(
    val sourceLang: String,
    val transcript: String,
    /** English bridge text when the offline fallback path is used. */
    val pivotEnglish: String?,
    val persian: String,
    val ttsSamples: FloatArray,
    val ttsSampleRate: Int,
    val audioMs: Long,
    val asrMs: Long,
    val pivotMs: Long,
    val mtMs: Long,
    val ttsMs: Long
)

/**
 * Live audio segment -> detected-language transcript -> Persian translation -> Persian voice.
 * Azure translation translates the recognized transcript directly from its source
 * language to Persian. If it is not configured or a request fails, the original offline
 * Whisper/Marian path remains available as a fallback.
 */
class DubProcessor(private val engines: Engines) {

    fun process(samples: FloatArray, sampleRate: Int = 16000, speed: Float = 1.0f): SegmentResult? {
        if (samples.isEmpty()) return null
        val audioMs = samples.size * 1000L / sampleRate
        if (rms(samples) < MIN_RMS) return null

        var t = SystemClock.elapsedRealtime()
        val asrResult = engines.asr.run(samples, sampleRate)
        val asrMs = SystemClock.elapsedRealtime() - t
        val lang = asrResult.lang.lowercase()
        val transcript = asrResult.text.trim()
        if (transcript.isEmpty() || looksLikeHallucination(transcript, lang)) return null

        var pivot: String? = null
        var pivotMs = 0L
        var mtMs = 0L
        val persian: String

        if (lang == "fa" || lang.startsWith("fa-")) {
            persian = transcript
        } else {
            var translated = ""
            val online = engines.onlineTranslator
            if (online != null) {
                t = SystemClock.elapsedRealtime()
                translated = runCatching { online.translate(transcript, lang) }
                    .onFailure { android.util.Log.w(TAG, "Online translation failed; using offline fallback", it) }
                    .getOrDefault("")
                mtMs += SystemClock.elapsedRealtime() - t
            }

            if (translated.isBlank()) {
                val english: String
                if (lang == "en" || lang.startsWith("en-")) {
                    english = transcript
                } else {
                    t = SystemClock.elapsedRealtime()
                    english = engines.translateAsr().run(samples, sampleRate).text.trim()
                    pivotMs = SystemClock.elapsedRealtime() - t
                }
                if (english.isEmpty() || looksLikeHallucination(english, lang)) return null
                pivot = english
                t = SystemClock.elapsedRealtime()
                translated = engines.translator.translate(english).trim()
                mtMs += SystemClock.elapsedRealtime() - t
            }
            if (translated.isBlank()) return null
            persian = translated
        }

        t = SystemClock.elapsedRealtime()
        val azureSamples = engines.onlineTts?.let { voice ->
            runCatching { voice.synthesize(persian) }
                .onFailure { android.util.Log.w(TAG, "Azure speech synthesis failed; using offline Piper voice", it) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { resample(it, voice.sampleRate, engines.tts.sampleRate) }
        }
        val ttsSamples = azureSamples ?: engines.tts.synthesize(persian, speed)
        val ttsMs = SystemClock.elapsedRealtime() - t

        return SegmentResult(
            sourceLang = lang,
            transcript = transcript,
            pivotEnglish = pivot,
            persian = persian,
            ttsSamples = ttsSamples,
            ttsSampleRate = engines.tts.sampleRate,
            audioMs = audioMs,
            asrMs = asrMs,
            pivotMs = pivotMs,
            mtMs = mtMs,
            ttsMs = ttsMs
        )
    }

    private fun resample(input: FloatArray, inputRate: Int, outputRate: Int): FloatArray {
        if (inputRate == outputRate || input.isEmpty()) return input
        val outputSize = (input.size.toDouble() * outputRate / inputRate).roundToInt().coerceAtLeast(1)
        return FloatArray(outputSize) { index ->
            val position = index.toDouble() * inputRate / outputRate
            val left = floor(position).toInt().coerceIn(0, input.lastIndex)
            val right = (left + 1).coerceAtMost(input.lastIndex)
            val fraction = (position - left).toFloat()
            input[left] + (input[right] - input[left]) * fraction
        }
    }

    private fun rms(samples: FloatArray): Float {
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        return sqrt(sum / samples.size).toFloat()
    }

    companion object {
        private const val TAG = "DubProcessor"
        private const val MIN_RMS = 0.002f

        private val HALLUCINATION_PHRASES = listOf(
            "thank you for watching",
            "thanks for watching",
            "please subscribe",
            "subscribe to my channel",
            "like and subscribe",
            "see you in the next video",
            "subtitles by",
            "transcribed by",
            "captions by",
            "amara.org",
            "www.",
            "music playing",
            "thank you so much for watching"
        )
        private val ONLY_NOISE_WORDS = setOf("music", "applause", "laughter", "silence", "noise")

        fun looksLikeHallucination(text: String, lang: String): Boolean {
            if (lang == "nn") return true
            val t = text.trim()
            if (t.count { it.isLetter() } < 2) return true
            if (t.count { it.isLetter() } * 3 < t.length) return true

            val lower = t.lowercase()
            if (HALLUCINATION_PHRASES.any { lower.contains(it) }) return true
            if (ONLY_NOISE_WORDS.contains(lower.filter { it.isLetter() })) return true

            val parts = lower.split(Regex("[-\\s]+")).filter { it.isNotEmpty() }
            if (parts.size >= 4) {
                val firsts = parts.map { it.first() }
                if (firsts.distinct().size == 1) return true
            }
            if (parts.size >= 5 && parts.toSet().size <= 2) return true
            return false
        }
    }
}
