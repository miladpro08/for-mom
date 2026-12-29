package com.formom.app.asr

import java.io.Closeable
import kotlin.math.sqrt

/**
 * Live streaming transcription for one capture stream.
 *
 * Audio arrives in small chunks (about 100 ms). While no utterance is open, the
 * last ~2.4 s are kept in a rolling buffer and tinylid checks it for speech every
 * 250 ms (tinylid's own Silero VAD ignores music, noise and silence). When it
 * hears English or Persian, a tinyasr live session starts with that language and
 * transcribes the buffered audio and everything after it: partial text streams to
 * [Listener.onPartial], final words arrive as commits, and the utterance ends at
 * end-of-turn, after a relative silence of 1 s, or at 15 s.
 *
 * No absolute volume threshold is used, so quiet recordings work the same way as
 * loud ones. Not thread-safe: feed chunks and call [close] from one worker thread.
 */
class TinyAsrStreamer(
    private val asr: TinyAsr,
    private val listener: Listener,
    private val lowCpu: Boolean = false
) : Closeable {

    interface Listener {
        /** Text of the open sentence, or "" when there is none. */
        fun onPartial(text: String)

        /** Final text of one utterance in [lang]. */
        fun onUtterance(lang: String, text: String, audioMs: Long)
    }

    // Rolling pre-utterance window used for language probing.
    private val rolling = ArrayDeque<FloatArray>()
    private var rollingSamples = 0
    private var rollingPeakRms = 0f
    private var sinceProbeSamples = 0

    private var session: TinyAsrSession? = null
    private var lang = ""
    private var committed = ArrayList<TinyAsrWord>()
    private var utteranceSamples = 0
    private var utterancePeakRms = 0f
    private var utteranceSilenceSamples = 0
    private var lastPartial = ""
    private var closed = false

    /** Feeds 16 kHz mono audio. */
    fun accept(samples: FloatArray) {
        if (closed || samples.isEmpty()) return
        val chunkRms = rms(samples)
        val n = samples.size

        val active = session
        if (active != null) {
            utteranceSamples += n
            if (chunkRms > utterancePeakRms) utterancePeakRms = chunkRms
            val quiet = utterancePeakRms > 0f && chunkRms < utterancePeakRms * SILENCE_RATIO
            utteranceSilenceSamples = if (quiet) utteranceSilenceSamples + n else 0

            val events = runCatching { active.push(samples, 0, n) }.getOrDefault(emptyList())
            handleEvents(events)
            if (session != null && (utteranceSilenceSamples >= SILENCE_FINALIZE_SAMPLES ||
                    utteranceSamples >= MAX_UTTERANCE_SAMPLES)
            ) {
                finalizeUtterance()
            }
            return
        }

        // No session yet: keep a rolling window and probe it for speech/language.
        addRolling(samples, chunkRms)
        sinceProbeSamples += n
        if (rollingSamples >= MIN_PROBE_SAMPLES && sinceProbeSamples >= PROBE_STEP_SAMPLES) {
            sinceProbeSamples = 0
            probeRolling()
        }
    }

    private fun addRolling(samples: FloatArray, chunkRms: Float) {
        rolling.addLast(samples)
        rollingSamples += samples.size
        if (chunkRms > rollingPeakRms) rollingPeakRms = chunkRms
        while (rollingSamples > PROBE_WINDOW_SAMPLES && rolling.isNotEmpty()) {
            rollingSamples -= rolling.removeFirst().size
        }
        // The window has a fixed length after the first fill; recompute its peak cheaply
        // only when the loudest chunk could have left the window.
        if (rollingSamples >= PROBE_WINDOW_SAMPLES && rolling.isNotEmpty()) {
            var peak = 0f
            for (c in rolling) {
                val r = rms(c)
                if (r > peak) peak = r
            }
            rollingPeakRms = peak
        }
    }

    private fun probeRolling() {
        val audio = FloatArray(rollingSamples)
        var pos = 0
        for (c in rolling) {
            System.arraycopy(c, 0, audio, pos, c.size)
            pos += c.size
        }
        val det = runCatching { asr.detectLanguage(audio) }.getOrNull() ?: return
        if (det.probability < TinyAsr.MIN_LANGUAGE_CONFIDENCE) return
        val s = asr.newStream(det.lang, beam = 0, lowCpu = lowCpu) ?: return

        session = s
        lang = det.lang
        committed = ArrayList()
        lastPartial = ""
        utteranceSamples = audio.size
        utterancePeakRms = rollingPeakRms
        utteranceSilenceSamples = 0
        rolling.clear()
        rollingSamples = 0
        rollingPeakRms = 0f
        sinceProbeSamples = 0

        handleEvents(runCatching { s.push(audio, 0, audio.size) }.getOrDefault(emptyList()))
        if (session != null && (utteranceSilenceSamples >= SILENCE_FINALIZE_SAMPLES ||
                utteranceSamples >= MAX_UTTERANCE_SAMPLES)
        ) {
            finalizeUtterance()
        }
    }

    private fun handleEvents(events: List<TinyAsrEvent>) {
        for (e in events) {
            when (e.type) {
                "commit" -> {
                    committed.addAll(e.words)
                    setPartial("")
                }

                "replace" -> {
                    committed = ArrayList(e.words)
                    setPartial("")
                }

                "partial" -> setPartial(joinTinyAsrWords(e.words + e.tail))

                "eou" -> if (e.eouP > 0.5f) {
                    finalizeUtterance()
                    return
                }
            }
        }
    }

    private fun setPartial(text: String) {
        if (text != lastPartial) {
            lastPartial = text
            listener.onPartial(text)
        }
    }

    private fun finalizeUtterance() {
        val s = session ?: return
        session = null
        val finalEvents = runCatching { s.finish() }.getOrDefault(emptyList())
        for (e in finalEvents) {
            when (e.type) {
                "commit" -> committed.addAll(e.words)
                "replace" -> committed = ArrayList(e.words)
                else -> {}
            }
        }
        runCatching { s.close() }
        val text = joinTinyAsrWords(committed)
        val outLang = lang
        val audioMs = utteranceSamples * 1000L / TinyAsr.SAMPLE_RATE
        committed = ArrayList()
        utteranceSamples = 0
        utterancePeakRms = 0f
        utteranceSilenceSamples = 0
        lang = ""
        setPartial("")
        if (text.isNotEmpty()) {
            listener.onUtterance(outLang, text, audioMs)
        }
    }

    /** Drops the open utterance without a result (audio interruption, session stop). */
    fun reset() {
        session?.let { runCatching { it.close() } }
        session = null
        committed = ArrayList()
        utteranceSamples = 0
        utterancePeakRms = 0f
        utteranceSilenceSamples = 0
        lang = ""
        lastPartial = ""
        rolling.clear()
        rollingSamples = 0
        rollingPeakRms = 0f
        sinceProbeSamples = 0
    }

    override fun close() {
        if (closed) return
        closed = true
        reset()
    }

    companion object {
        const val PROBE_WINDOW_SAMPLES = 38_400        // 2.4 s rolling window
        const val MIN_PROBE_SAMPLES = 24_000           // wait for 1.5 s of audio before the first probe
        const val PROBE_STEP_SAMPLES = 4_000           // probe every 250 ms
        const val SILENCE_RATIO = 0.05f                // -26 dB below the utterance peak counts as silence
        const val SILENCE_FINALIZE_SAMPLES = 16_000    // 1.0 s of relative silence finishes the utterance
        const val MAX_UTTERANCE_SAMPLES = 240_000      // 15 s cap keeps the dub close to real time

        private fun rms(samples: FloatArray): Float {
            var sum = 0.0
            for (s in samples) sum += s.toDouble() * s
            return sqrt(sum / samples.size).toFloat()
        }
    }
}
