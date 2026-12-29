package com.formom.app.asr

import com.formom.app.audio.WavUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import kotlin.math.sqrt

/**
 * Real end-to-end tests of the TinyASR native library through the same JNI bridge
 * that the Android app uses.
 *
 * They run only when a host build of libtinyasr_jni.so and the real model folder
 * are provided:
 *   -Dtinyasr.lib=/path/libtinyasr_jni.so -Dtinyasr.models.dir=/path/models
 * CI sets these. Without them the tests are skipped, not failed.
 */
class TinyAsrIntegrationTest {

    companion object {
        private var asr: TinyAsr? = null
        private var enClip: FloatArray? = null
        private var faClip: FloatArray? = null

        @JvmStatic
        @BeforeClass
        fun setUp() {
            val lib = System.getProperty("tinyasr.lib").orEmpty()
            val dir = File(System.getProperty("tinyasr.models.dir").orEmpty())
            if (lib.isBlank() || !File(lib).isFile || !dir.isDirectory) return
            if (!File(dir, com.formom.app.models.ModelCatalog.TINYASR_MODEL).isFile) return
            asr = TinyAsr.fromDir(dir, 2)
            enClip = loadWav("tinyasr.en.wav", "src/main/assets/benchmark_en.wav")
            faClip = loadWav("tinyasr.fa.wav", "src/main/assets/benchmark_fa.wav")
        }

        private fun loadWav(prop: String, fallback: String): FloatArray? {
            val path = System.getProperty(prop).orEmpty().ifBlank { fallback }
            val f = File(path)
            if (!f.isFile) return null
            return FileInputStream(f).use { WavUtils.readPcm16Mono(it, 16000) }
        }
    }

    private fun engine(): TinyAsr {
        val e = asr
        assumeTrue("TinyASR host library or models are not configured", e != null)
        return e!!
    }

    private fun chunked(samples: FloatArray, chunk: Int = 1600): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        var pos = 0
        while (pos < samples.size) {
            val n = minOf(chunk, samples.size - pos)
            out.add(samples.copyOfRange(pos, pos + n))
            pos += n
        }
        return out
    }

    private class CollectingListener : TinyAsrStreamer.Listener {
        val utterances = ArrayList<Triple<String, String, Long>>()
        val partials = ArrayList<String>()
        override fun onPartial(text: String) {
            if (text.isNotEmpty()) partials.add(text)
        }

        override fun onUtterance(lang: String, text: String, audioMs: Long) {
            utterances.add(Triple(lang, text, audioMs))
        }
    }

    private fun runStreamer(e: TinyAsr, audio: FloatArray): CollectingListener {
        val l = CollectingListener()
        val streamer = TinyAsrStreamer(e, l)
        streamer.use { s ->
            for (c in chunked(audio)) s.accept(c)
            // silence tail so a pending utterance is finalized
            repeat(12) { s.accept(FloatArray(1600)) }
        }
        return l
    }

    @Test
    fun loadsEnglishAndPersianModel() {
        val e = engine()
        assertTrue("languages: ${e.languages}", e.languages.any { it.equals("en", true) })
        assertTrue("languages: ${e.languages}", e.languages.any { it.equals("fa", true) })
        assertTrue(e.candidates.contains("en"))
        assertTrue(e.candidates.contains("fa"))
    }

    @Test
    fun recognizesEnglishSpeechOffline() {
        val e = engine()
        val clip = enClip
        assumeTrue("English clip is missing", clip != null)
        val started = System.nanoTime()
        val r = e.transcribe(clip!!)
        val ms = (System.nanoTime() - started) / 1_000_000
        println("English: lang=${r.lang} asr=${ms}ms text=${r.text}")
        assertEquals("en", r.lang)
        assertTrue(r.text, r.text.lowercase().contains("nightfall"))
        assertTrue(r.text, r.text.lowercase().contains("lamps"))
        assertTrue("English ASR took $ms ms", ms < 10_000)
    }

    @Test
    fun recognizesPersianSpeechOffline() {
        val e = engine()
        val clip = faClip
        assumeTrue("Persian clip is missing", clip != null)
        val started = System.nanoTime()
        val r = e.transcribe(clip!!)
        val ms = (System.nanoTime() - started) / 1_000_000
        println("Persian: lang=${r.lang} asr=${ms}ms text=${r.text}")
        assertEquals("fa", r.lang)
        assertTrue(r.text, r.text.contains("بزرگترین"))
        assertTrue(r.text, r.text.contains("مسابقه"))
        assertTrue(r.text, r.text.contains("دسامبر"))
        assertTrue("Persian ASR took $ms ms", ms < 10_000)
    }

    @Test
    fun streamerProducesPartialsAndFinalUtterance() {
        val e = engine()
        val clip = faClip
        assumeTrue("Persian clip is missing", clip != null)
        val l = runStreamer(e, clip!!)
        println("Persian streaming: utterances=${l.utterances} partials=${l.partials.size}")
        assertTrue("expected partial text from the live session", l.partials.isNotEmpty())
        assertTrue("expected one Persian utterance", l.utterances.any { it.first == "fa" })
        val text = l.utterances.joinToString(" ") { it.second }
        assertTrue(text, text.contains("بزرگترین"))
        assertTrue(text, text.contains("مسابقه"))
    }

    @Test
    fun mixedLanguageAudioSwitchesLanguagePerUtterance() {
        val e = engine()
        val en = enClip
        val fa = faClip
        assumeTrue("Clips are missing", en != null && fa != null)
        val gap = FloatArray(16000)
        val mixed = en!! + gap + fa!!
        val l = runStreamer(e, mixed)
        println("Mixed streaming: utterances=${l.utterances}")
        val langs = l.utterances.map { it.first }
        assertTrue("languages: $langs", langs.contains("en"))
        assertTrue("languages: $langs", langs.contains("fa"))
        val enText = l.utterances.filter { it.first == "en" }.joinToString(" ") { it.second }.lowercase()
        val faText = l.utterances.filter { it.first == "fa" }.joinToString(" ") { it.second }
        assertTrue(enText, enText.contains("nightfall"))
        assertTrue(faText, faText.contains("بزرگترین"))
    }

    @Test
    fun longAudioIsTranscribedCompletely() {
        val e = engine()
        val fa = faClip
        assumeTrue("Persian clip is missing", fa != null)
        val long = fa!! + FloatArray(8000) + fa + FloatArray(8000) + fa
        val started = System.nanoTime()
        val r = e.transcribeAs(long, "fa")
        val ms = (System.nanoTime() - started) / 1_000_000
        val count = Regex("بزرگترین").findAll(r.text).count()
        println("Long audio: ${long.size / 16000}s, asr=${ms}ms, occurrences=$count")
        assertTrue(count >= 2)
        assertTrue("long audio took $ms ms", ms < 30_000)
    }

    @Test
    fun recognizesPersianWithBackgroundNoise() {
        val e = engine()
        val fa = faClip
        assumeTrue("Persian clip is missing", fa != null)
        val rnd = java.util.Random(42)
        var speech = 0.0
        for (s in fa!!) speech += s.toDouble() * s
        val speechRms = sqrt(speech / fa.size)
        val noiseRms = (speechRms * 0.05).toFloat() // gentle background noise, about -26 dB
        val noisy = FloatArray(fa.size) { i ->
            val n = (rnd.nextGaussian() * noiseRms).toFloat()
            (fa[i] + n).coerceIn(-1f, 1f)
        }
        val r = e.transcribe(noisy)
        println("Noisy Persian: lang=${r.lang} text=${r.text}")
        assertEquals("fa", r.lang)
        val hits = listOf("بزرگترین", "مسابقه", "دسامبر").count { r.text.contains(it) }
        assertTrue("expected at least 2 of 3 key words, got: ${r.text}", hits >= 2)
    }

    @Test
    fun interruptionAndRecoveryKeepsEngineUsable() {
        val e = engine()
        val en = enClip
        assumeTrue("English clip is missing", en != null)
        // Start a live session, feed part of the audio, then drop it like an interrupted capture.
        val session = e.newStream("en")
        assertNotNull(session)
        val half = en!!.copyOfRange(0, en.size / 2)
        session!!.push(half, 0, half.size)
        session.close()
        // Recovery: a fresh session still recognizes the full clip.
        val l = runStreamer(e, en)
        val text = l.utterances.joinToString(" ") { it.second }.lowercase()
        println("Recovery streaming: utterances=${l.utterances}")
        assertTrue(text, text.contains("nightfall"))
        // And the file path works too.
        val r = e.transcribe(en)
        assertTrue(r.text.lowercase().contains("nightfall"))
    }

    @Test
    fun developmentConfigIsEmptyAudioIgnored() {
        val e = engine()
        val r = e.transcribe(FloatArray(16000))
        assertTrue(r.text.isEmpty())
        val l = runStreamer(e, FloatArray(32000))
        assertTrue(l.utterances.isEmpty())
        assertFalse(l.partials.isNotEmpty())
    }
}
