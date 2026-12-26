package com.formom.app.pipeline

import android.content.Context
import com.formom.app.asr.WhisperAsr
import com.formom.app.models.ModelCatalog
import com.formom.app.models.ModelManager
import com.formom.app.mt.AzurePersianTranslator
import com.formom.app.mt.MarianTranslator
import com.formom.app.mt.TranslationKeyStore
import com.formom.app.tts.AzureSpeechTts
import com.formom.app.tts.PersianTts
import java.io.Closeable
import java.io.File

/**
 * Holds all loaded AI models and the optional online translator for one dubbing session.
 * Native models are loaded once and released when the session stops.
 */
class Engines private constructor(
    private val modelsDir: File,
    private val asrThreads: Int,
    val asr: WhisperAsr,
    val translator: MarianTranslator,
    val onlineTranslator: AzurePersianTranslator?,
    val onlineTts: AzureSpeechTts?,
    val tts: PersianTts,
    val vadModel: File
) : Closeable {

    private var translateAsr: WhisperAsr? = null

    /** Whisper configured with task=translate. Used only by the offline fallback path. */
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
            EngineDiagnostics.stage(context, "Whisper ASR: loaded; offline fallback translator: loading")
            val translator = try {
                MarianTranslator.load(dir, 2)
            } catch (e: Exception) {
                asr.close()
                throw e
            }
            EngineDiagnostics.stage(context, "Offline fallback ready; Persian TTS: loading")
            val tts = try {
                PersianTts.load(dir, 2)
            } catch (e: Exception) {
                asr.close()
                translator.close()
                throw e
            }
            val credentials = TranslationKeyStore.load(context)
            val online = credentials?.let {
                runCatching { AzurePersianTranslator(it.translatorKey, it.region) }.getOrNull()
            }
            val onlineTts = credentials?.speechKey?.takeIf { it.isNotBlank() }?.let { key ->
                credentials?.let { runCatching { AzureSpeechTts(key, it.region) }.getOrNull() }
            }
            EngineDiagnostics.stage(
                context,
                if (online != null) "All engines loaded; Azure Persian translation" +
                    if (onlineTts != null) " and neural voice enabled" else " enabled; local Piper voice active"
                else "All engines loaded; offline translation fallback active"
            )
            return Engines(
                modelsDir = dir,
                asrThreads = asrThreads,
                asr = asr,
                translator = translator,
                onlineTranslator = online,
                onlineTts = onlineTts,
                tts = tts,
                vadModel = File(dir, ModelCatalog.VAD_PATH)
            )
        }
    }
}
