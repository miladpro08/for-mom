package com.formom.app.pipeline

import android.util.Log
import com.formom.app.asr.TinyAsrStreamer
import com.formom.app.audio.AudioPlayer
import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Live dubbing session: TinyASR streaming transcription -> translation -> TTS.
 *
 * Threads:
 *  - capture thread: [acceptSamples] queues 100 ms audio chunks (bounded, oldest dropped)
 *  - ASR worker: TinyAsrStreamer turns chunks into utterances (tinylid picks the language)
 *  - dub worker: DubProcessor translates and synthesizes each utterance, then plays it
 */
class SessionPipeline(
    private val engines: Engines,
    private val listener: Listener,
    private val speed: Float = 1.0f
) : Closeable {

    interface Listener {
        /** Open sentence text from the live session while the speaker talks. */
        fun onPartial(text: String)
        fun onResult(result: SegmentResult, latencyMs: Long)
        fun onBacklogDropped()
    }

    private data class Utterance(val lang: String, val text: String, val audioMs: Long, val queuedAtMs: Long)

    private val processor = DubProcessor(engines)
    private val player = AudioPlayer()
    private val chunks = ArrayBlockingQueue<FloatArray>(30) // about 3 s of 100 ms chunks
    private val utterances = ArrayBlockingQueue<Utterance>(2)

    @Volatile
    private var running = false
    private var recWorker: Thread? = null
    private var dubWorker: Thread? = null

    private val streamer = TinyAsrStreamer(
        asr = engines.asr,
        lowCpu = engines.streamLowCpu,
        listener = object : TinyAsrStreamer.Listener {
            override fun onPartial(text: String) {
                if (running) listener.onPartial(text)
            }

            override fun onUtterance(lang: String, text: String, audioMs: Long) {
                if (!running) return
                val u = Utterance(lang, text, audioMs, nowMs())
                if (!utterances.offer(u)) {
                    utterances.poll()
                    utterances.offer(u)
                    listener.onBacklogDropped()
                }
            }
        }
    )

    fun start() {
        if (running) return
        running = true
        player.start(engines.tts.sampleRate)
        recWorker = Thread({ recLoop() }, "formom-asr").also { it.start() }
        dubWorker = Thread({ dubLoop() }, "formom-dub").also { it.start() }
    }

    /** Called on the audio capture thread. Never blocks the capture loop. */
    fun acceptSamples(samples: FloatArray) {
        if (!running || samples.isEmpty()) return
        if (!chunks.offer(samples)) {
            chunks.poll()
            chunks.offer(samples)
            listener.onBacklogDropped()
        }
    }

    private fun recLoop() {
        while (running) {
            val chunk = try {
                chunks.poll(100, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                break
            } ?: continue
            if (!running) break
            try {
                streamer.accept(chunk)
            } catch (e: Exception) {
                Log.w(TAG, "Streaming ASR failed on one chunk", e)
            }
        }
    }

    private fun dubLoop() {
        while (running) {
            val u = try {
                utterances.poll(100, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                break
            } ?: continue
            if (!running) break
            try {
                val result = processor.processTranscript(u.lang, u.text, u.audioMs, speed) ?: continue
                val latency = (nowMs() - u.queuedAtMs).coerceAtLeast(0)
                if (running) {
                    listener.onResult(result, latency)
                    if (result.ttsSamples.isNotEmpty()) {
                        player.enqueue(result.ttsSamples, dropOld = true)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Utterance processing failed", e)
            }
        }
    }

    /** Stops the workers and releases native resources. Call after capture has stopped. */
    override fun close() {
        running = false
        recWorker?.interrupt()
        dubWorker?.interrupt()
        val r = recWorker
        val d = dubWorker
        recWorker = null
        dubWorker = null
        if (r != null && r !== Thread.currentThread()) runCatching { r.join(30_000) }
        if (d != null && d !== Thread.currentThread()) runCatching { d.join(30_000) }
        runCatching { streamer.close() }
        player.stop()
    }

    companion object {
        private const val TAG = "SessionPipeline"
        private fun nowMs(): Long = System.nanoTime() / 1_000_000
    }
}
