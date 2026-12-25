package com.formom.app.pipeline

import android.content.Context
import com.formom.app.asr.WhisperAsr
import com.formom.app.models.ModelCatalog
import com.formom.app.models.ModelManager
import com.formom.app.mt.MarianTranslator
import com.formom.app.tts.PersianTts
import java.io.Closeable
import java.io.File

/**
 * Holds all loaded AI models for one dubbing session. Loading is CPU and
 * memory heavy, so a session loads once and releases everything when it stops.
 */
class Engines private constructor(
    private val modelsDir: File,
    private val asrThreads: Int,
    val asr: WhisperAsr,
    val translator: MarianTranslator,
    val tts: PersianTts,
    val vadModel: File
) : Closeable {

    private var translateAsr: WhisperAsr? = null

    /** Whisper configured with task=translate. Loaded only when a non-English, non-Persian language appears. */
    @Synchronized
    fun translateAsr(): WhisperAsr {
        translateAsr?.let { return it }
        return WhisperAsr.create(modelsDir, "translate", asrThreads).also { translateAsr = it }
    }

    override fun close() {
        runCatching { translateAsr?.close() }
        runCatching { asr.close() }
        runCatching { translator.close() }
        runCatching { tts.close() }
    }

    companion object {
        fun recommendedThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        fun load(context: Context): Engines {
            val dir = ModelManager.modelsDir(context)
            if (!ModelCatalog.isReady(dir)) {
                throw IllegalStateException("AI models are not installed yet. Download them first.")
            }
            val asrThreads = recommendedThreads()
            EngineDiagnostics.stage(context, "Whisper ASR: loading")
            val asr = WhisperAsr.create(dir, "transcribe", asrThreads)
            EngineDiagnostics.stage(context, "Whisper ASR: loaded; Marian translation: loading")
            val translator = try {
                MarianTranslator.load(dir, 2)
            } catch (e: Exception) {
                asr.close()
                throw e
            }
            EngineDiagnostics.stage(context, "Marian translation: loaded; Persian TTS: loading")
            val tts = try {
                PersianTts.load(dir, 2)
            } catch (e: Exception) {
                asr.close()
                translator.close()
                throw e
            }
            EngineDiagnostics.stage(context, "All engines loaded")
            return Engines(
                modelsDir = dir,
                asrThreads = asrThreads,
                asr = asr,
                translator = translator,
                tts = tts,
                vadModel = File(dir, ModelCatalog.VAD_PATH)
            )
        }
    }
}
