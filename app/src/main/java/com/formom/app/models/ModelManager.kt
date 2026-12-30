package com.formom.app.models

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import java.io.File

/**
 * Local model setup for For Mom.
 *
 * All AI models (TinyASR, Silero VAD, Khadijah female Persian Matcha TTS voice, Marian English → Persian translation)
 * are built into the APK as assets. There is no downloader and no network code: the first launch
 * verifies and unpacks the bundled files into private storage, and later launches reuse the
 * verified local copy. Call [prepare] from a background thread (it is CPU and disk heavy).
 */
object ModelManager {
    private const val TAG = "ModelManager"
    private const val STAGING_DIR = "models.staging"
    private const val OLD_DIR = "models.old"

    fun modelsDir(context: Context): File = File(context.filesDir, "models")

    private fun assetSource(context: Context): BundledAssetSource {
        val assets: AssetManager = context.assets
        return object : BundledAssetSource {
            override fun exists(assetPath: String): Boolean =
                try {
                    assets.open(assetPath, AssetManager.ACCESS_STREAMING).use { true }
                } catch (e: Exception) {
                    false
                }

            override fun open(assetPath: String) = assets.open(assetPath, AssetManager.ACCESS_STREAMING)
        }
    }

    fun installer(context: Context): BundledModelsInstaller {
        val app = context.applicationContext
        val root = modelsDir(app)
        return BundledModelsInstaller(
            source = assetSource(app),
            root = root,
            staging = File(app.filesDir, STAGING_DIR),
            old = File(app.filesDir, OLD_DIR)
        )
    }

    /** Fast check: the verified local copy exists for this app build and all files have the right size. */
    fun isPrepared(context: Context): Boolean = installer(context).isPrepared()

    /**
     * Verifies and unpacks the built-in models on first launch, or reuses the verified local copy.
     * Blocks until done, so call it on a background thread. Throws [ModelInstallException] with a
     * user-readable message on failure; no network is used and calling it again retries locally.
     */
    fun prepare(context: Context, onStage: (String) -> Unit = {}): BundledPrepareResult {
        val app = context.applicationContext
        removeObsoleteFiles(app)
        return installer(app).prepare(onStage)
    }

    /**
     * Removes files left by older For Mom versions (Whisper models from 1.0.x, partial download
     * folders and archives from 1.1.0). The bundled models are not touched.
     */
    fun removeObsoleteFiles(context: Context) {
        val root = modelsDir(context)
        val obsolete = listOf(
            File(root, ModelCatalog.LEGACY_WHISPER_DIR),
            File(root, ".tmp-tinyasr"),
            File(root, ".tmp-tts"),
            File(root, ".tmp-whisper"),
            File(root, ".tmp-whisper.gz"),
            File(context.cacheDir, "whisper-tiny.tar.bz2"),
            File(context.cacheDir, "whisper-tiny.tar.bz2.part"),
            File(context.cacheDir, "vits-piper-fa.tar.bz2"),
            File(context.cacheDir, "en-fa.tzf.gz"),
            File(context.cacheDir, "silero_vad.onnx.gz"),
            File(context.cacheDir, "tinylid.bin.gz"),
            File(context.cacheDir, "tinypar.tpar.gz")
        )
        for (f in obsolete) {
            if (f.exists()) {
                val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                if (!ok) Log.w(TAG, "Could not delete obsolete ${f.absolutePath}")
                else Log.i(TAG, "Removed obsolete file: ${f.absolutePath}")
            }
        }
    }
}
