package com.formom.app.bench

import android.content.Context
import android.os.Build
import com.formom.app.audio.WavUtils
import com.formom.app.pipeline.DubProcessor
import com.formom.app.pipeline.Engines
import com.formom.app.pipeline.SegmentResult
import java.util.Locale

/**
 * On-phone benchmark of the complete chain on bundled speech clips:
 * TinyASR (file transcription) -> Marian en-fa -> Persian TTS.
 * Results can be shared as text from the main screen.
 */
object Benchmark {

    fun run(context: Context, onStage: (String) -> Unit): String {
        val app = context.applicationContext
        val engines = Engines.load(app)
        try {
            val samples = app.assets.open("benchmark_en.wav").use { WavUtils.readPcm16Mono(it, 16000) }
            val audioSec = samples.size / 16000f
            val processor = DubProcessor(engines)
            val lines = ArrayList<String>()

            lines += "For Mom benchmark v1.1.1 (TinyASR)"
            lines += "Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})"
            lines += "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            lines += "ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}"
            lines += "CPU cores: ${Runtime.getRuntime().availableProcessors()}"
            lines += "Threads: TinyASR ${Engines.recommendedThreads()}, translation 2, TTS 2"
            lines += "Clip: ${fmt(audioSec)} s of English speech"
            lines += "Models: TinyASR en-fa INT4, Marian en-fa int8, Piper fa_IR gyro int8"
            lines += ""

            onStage("warming up models")
            runCatching { processor.process(samples, 16000, 1.0f) }

            val runs = 3
            var asrTotal = 0L
            var mtTotal = 0L
            var ttsTotal = 0L
            var endToEndTotal = 0L
            var last: SegmentResult? = null

            for (i in 1..runs) {
                onStage("run $i of $runs")
                val started = System.nanoTime()
                val result = processor.process(samples, 16000, 1.0f)
                    ?: throw IllegalStateException("The benchmark clip was not recognized.")
                val endToEnd = (System.nanoTime() - started) / 1_000_000
                last = result
                asrTotal += result.asrMs
                mtTotal += result.mtMs
                ttsTotal += result.ttsMs
                endToEndTotal += endToEnd
                val processing = result.asrMs + result.mtMs + result.ttsMs
                lines += "Run $i: TinyASR ${result.asrMs} ms, translation ${result.mtMs} ms, TTS ${result.ttsMs} ms | processing $processing ms, end-to-end $endToEnd ms"
            }

            val avgAsr = asrTotal / runs
            val avgMt = mtTotal / runs
            val avgTts = ttsTotal / runs
            val avgEnd = endToEndTotal / runs
            lines += ""
            lines += "Average: TinyASR $avgAsr ms, translation $avgMt ms, TTS $avgTts ms"
            lines += "Average end-to-end: $avgEnd ms for ${fmt(audioSec)} s of speech"
            lines += "Real-time factor (end-to-end / audio): ${fmt(avgEnd / (audioSec * 1000f))}"
            lines += "Detected language: ${last?.sourceLang ?: "?"}"
            lines += "Transcript: ${last?.transcript ?: ""}"
            lines += "Persian: ${last?.persian ?: ""}"
            val ttsSec = (last?.ttsSamples?.size ?: 0) / (last?.ttsSampleRate ?: 22050).toFloat()
            lines += "Persian speech generated: ${fmt(ttsSec)} s"
            val rt = Runtime.getRuntime()
            val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
            lines += "Java heap in use after run: $usedMb MB"
            lines += ""
            lines += "Persian clip test"
            val faResult: Pair<SegmentResult?, Float>? = runCatching {
                val fa = app.assets.open("benchmark_fa.wav").use { WavUtils.readPcm16Mono(it, 16000) }
                processor.process(fa, 16000, 1.0f) to fa.size / 16000f
            }.getOrNull()
            val fa = faResult?.first
            if (faResult != null && fa != null) {
                val faSec = faResult.second
                lines += "Persian clip: ${fmt(faSec)} s"
                lines += "Detected language: ${fa.sourceLang}"
                lines += "Transcript: ${fa.transcript}"
                lines += "Persian speech generated: ${fmt((fa.ttsSamples.size) / fa.ttsSampleRate.toFloat())} s"
                lines += "Timing: TinyASR ${fa.asrMs} ms, TTS ${fa.ttsMs} ms"
            } else {
                lines += "Persian clip not available in this build."
            }
            lines += ""
            lines += "Note: a real-time factor below 1.0 means the phone processes audio faster than real time."
            return lines.joinToString("\n")
        } finally {
            runCatching { engines.close() }
        }
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)
}
