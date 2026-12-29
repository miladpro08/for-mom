package com.formom.app.pipeline

import kotlin.math.sqrt

data class SegmentResult(
    val sourceLang: String,
    val transcript: String,
    val persian: String,
    val ttsSamples: FloatArray,
    val ttsSampleRate: Int,
    val audioMs: Long,
    val asrMs: Long,
    val mtMs: Long,
    val ttsMs: Long
)

/**
 * One speech utterance -> Persian text and Persian speech.
 *
 * The speech was recognized by TinyASR (English or Persian):
 *  - Persian: use the transcript directly (no translation).
 *  - English: transcript -> Marian en-fa.
 */
class DubProcessor(private val engines: Engines) {

    /**
     * File mode / segment mode: a recorded utterance in 16 kHz (or [sampleRate]) mono
     * audio. TinyASR's language ID picks English or Persian for the segment.
     */
    fun process(samples: FloatArray, sampleRate: Int = 16000, speed: Float = 1.0f): SegmentResult? {
        if (samples.isEmpty()) return null
        val audioMs = samples.size * 1000L / sampleRate
        if (rms(samples) < MIN_RMS) return null

        val started = System.nanoTime()
        val asrResult = engines.asr.transcribe(samples, sampleRate)
        val asrMs = (System.nanoTime() - started) / 1_000_000
        return finish(asrResult.lang, asrResult.text.trim(), audioMs, asrMs, speed)
    }

    /** Streaming mode: the text was already recognized by a TinyASR live session. */
    fun processTranscript(
        lang: String,
        transcript: String,
        audioMs: Long,
        speed: Float = 1.0f
    ): SegmentResult? = finish(lang, transcript.trim(), audioMs, 0L, speed)

    private fun finish(
        rawLang: String,
        transcript: String,
        audioMs: Long,
        asrMs: Long,
        speed: Float
    ): SegmentResult? {
        if (transcript.isEmpty()) return null
        val lang = normalizeLang(rawLang)
        if (lang != "fa" && lang != "en") return null
        if (looksLikeHallucination(transcript, lang)) return null

        val persian: String
        var mtMs = 0L
        if (lang == "fa") {
            persian = transcript
        } else {
            val t = System.nanoTime()
            val translated = engines.translator.translate(transcript).trim()
            mtMs = (System.nanoTime() - t) / 1_000_000
            if (translated.isEmpty()) return null
            persian = translated
        }

        val t = System.nanoTime()
        val ttsSamples = engines.tts.synthesize(persian, speed)
        val ttsMs = (System.nanoTime() - t) / 1_000_000

        return SegmentResult(
            sourceLang = lang,
            transcript = transcript,
            persian = persian,
            ttsSamples = ttsSamples,
            ttsSampleRate = engines.tts.sampleRate,
            audioMs = audioMs,
            asrMs = asrMs,
            mtMs = mtMs,
            ttsMs = ttsMs
        )
    }

    private fun normalizeLang(lang: String): String =
        lang.trim().lowercase().substringBefore('-').substringBefore('_')

    private fun rms(samples: FloatArray): Float {
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        return sqrt(sum / samples.size).toFloat()
    }

    companion object {
        private const val MIN_RMS = 0.002f

        private val NOISE_PHRASES = listOf(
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

        /**
         * Filters typical ASR output on silence, music or noise. This is important
         * for live dubbing because non-speech audio is frequent.
         */
        fun looksLikeHallucination(text: String, lang: String): Boolean {
            val t = text.trim()
            if (t.count { it.isLetter() } < 2) return true
            if (t.count { it.isLetter() } * 3 < t.length) return true

            val lower = t.lowercase()
            if (NOISE_PHRASES.any { lower.contains(it) }) return true
            if (ONLY_NOISE_WORDS.contains(lower.filter { it.isLetter() })) return true

            val parts = lower.split(Regex("[-\\s]+")).filter { it.isNotEmpty() }
            if (parts.size >= 4) {
                // "H-h-h-h-h", "a-a-a-a"
                val firsts = parts.map { it.first() }
                if (firsts.distinct().size == 1) return true
            }
            // "you you you you you", "la la la la la"
            if (parts.size >= 5 && parts.toSet().size <= 2) return true
            return false
        }
    }
}
