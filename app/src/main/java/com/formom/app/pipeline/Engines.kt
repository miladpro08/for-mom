package com.formom.app.pipeline

import android.content.Context
import com.formom.app.asr.TinyAsr
import com.formom.app.models.ModelCatalog
import com.formom.app.models.ModelManager
import com.formom.app.mt.MarianTranslator
import com.formom.app.tts.PersianTts
import java.io.Closeable
import java.io.File

/**
 * Holds all loaded AI models for one dubbing session. Loading is CPU and
 * memory heavy, so a session loads once and releases everything when it stops.
 *
 * Pipeline: TinyASR (speech → text) → Marian (English → Persian text) →
 * Piper voice (Persian text → speech).
 *
 * The models are built into the APK. If the verified local copy is not ready yet,
 * [load] unpacks it from the bundled assets first (no network is used).
 */
class Engines private constructor(
    val asr: TinyAsr,
    val translator: MarianTranslator,
    val tts: PersianTts,
    val vadModel: File,
    val streamLowCpu: Boolean
) : Closeable {

    override fun close() {
        runCatching { asr.close() }
        runCatching { translator.close() }
        runCatching { tts.close() }
    }

    companion object {
        fun recommendedThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        fun load(context: Context): Engines {
            val app = context.applicationContext
            val dir = ModelManager.modelsDir(app)
            ModelManager.prepare(app)
            if (!ModelCatalog.isReady(dir)) {
                throw IllegalStateException(
                    "The built-in AI models are not ready. Open For Mom and tap Retry model setup."
                )
            }
            val asrThreads = recommendedThreads()
            EngineDiagnostics.stage(app, "TinyASR: loading")
            val asr = TinyAsr.fromDir(dir, asrThreads)
            EngineDiagnostics.stage(app, "TinyASR: loaded; Marian translation: loading")
            val translator = try {
                MarianTranslator.load(dir, 2)
            } catch (e: Exception) {
                asr.close()
                throw e
            }
            EngineDiagnostics.stage(app, "Marian translation: loaded; Persian TTS: loading")
            val tts = try {
                PersianTts.load(dir, 2)
            } catch (e: Exception) {
                asr.close()
                translator.close()
                throw e
            }
            EngineDiagnostics.stage(app, "All engines loaded")
            return Engines(
                asr = asr,
                translator = translator,
                tts = tts,
                vadModel = File(dir, ModelCatalog.VAD_PATH),
                // Live sessions save CPU on phones with few cores.
                streamLowCpu = Runtime.getRuntime().availableProcessors() <= 4
            )
        }
    }
}
