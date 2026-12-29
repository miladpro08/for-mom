package com.formom.app.models

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/** Read-only view of the model files inside the APK assets. */
interface BundledAssetSource {
    fun exists(assetPath: String): Boolean
    fun open(assetPath: String): InputStream
}

/** A user-readable model setup error. The message is shown in the app and never mentions downloads. */
class ModelInstallException(message: String, cause: Throwable? = null) : IOException(message, cause)

data class BundledPrepareResult(val reused: Boolean, val bytes: Long)

/**
 * Unpacks the AI models that are built into the APK into private app storage.
 *
 * - No network code exists here; every source file comes from [source] (the APK assets).
 * - The first launch checks that each bundled asset exists, checks its SHA-256, unpacks it
 *   into a staging folder using temporary files, verifies the extracted files (size and SHA-256),
 *   writes a readiness marker and then swaps the staging folder into place. The marker is written
 *   only after every check passed.
 * - Later launches see a valid marker and verified local files and reuse them without reading
 *   the assets again.
 * - On any failure the staging folder is deleted, the marker is not written, and
 *   [ModelInstallException] carries a meaningful message. Calling [prepare] again retries locally.
 */
class BundledModelsInstaller(
    private val source: BundledAssetSource,
    private val root: File,
    private val staging: File = File(root.parentFile, root.name + ".staging"),
    private val old: File = File(root.parentFile, root.name + ".old")
) {
    /**
     * Returns true when the local copy was unpacked, verified and marked ready for this exact
     * catalog, and every local model file still has its expected size.
     */
    fun isPrepared(): Boolean = markerMatches(root) && ModelCatalog.isReady(root)

    /**
     * Ensures the verified local model copy exists. [onStage] is called with short status text
     * on the calling thread. Returns whether the existing local copy was reused.
     * Throws [ModelInstallException] if the bundled files are missing, damaged or cannot be
     * unpacked; nothing is downloaded.
     */
    @Synchronized
    fun prepare(onStage: (String) -> Unit = {}): BundledPrepareResult {
        root.parentFile?.mkdirs()
        if (isPrepared()) {
            onStage("Built-in models are ready")
            return BundledPrepareResult(reused = true, bytes = ModelCatalog.EXTRACTED_BYTES)
        }

        deleteRecursively(staging)
        try {
            onStage("Checking built-in model files…")
            for (path in ModelCatalog.bundledAssetPaths()) {
                if (!source.exists(path)) {
                    throw ModelInstallException(
                        "The built-in model file $path is missing from this app build. " +
                            "Reinstall For Mom to restore it."
                    )
                }
            }

            val free = root.parentFile?.usableSpace ?: Long.MAX_VALUE
            if (free < ModelCatalog.EXTRACTED_BYTES + MIN_FREE_EXTRA) {
                throw ModelInstallException(
                    "Not enough free storage to unpack the built-in AI models. For Mom needs about " +
                        "${formatMb(ModelCatalog.EXTRACTED_BYTES + MIN_FREE_EXTRA)} free, but only " +
                        "${formatMb(free)} is available. Free up space and tap Retry model setup."
                )
            }
            if (!staging.mkdirs() && !staging.isDirectory) {
                throw ModelInstallException("Could not create a staging folder for the built-in models. Free up space and tap Retry model setup.")
            }

            onStage("Unpacking TinyASR speech model…")
            for (f in ModelCatalog.TINYASR_FILES) extractPlain(f)

            onStage("Unpacking voice activity detector…")
            extractPlain(ModelCatalog.VAD_FILE)

            onStage("Unpacking Persian voice…")
            extractTts()

            onStage("Unpacking English → Persian translator…")
            for (f in ModelCatalog.MT_FILES) extractPlain(f)

            onStage("Verifying extracted models…")
            if (!ModelCatalog.isReady(staging)) {
                throw ModelInstallException(
                    "The built-in AI models did not pass verification after unpacking. " +
                        "Free up space and tap Retry model setup."
                )
            }
            writeMarker(staging)

            onStage("Finishing model setup…")
            publish()
            return BundledPrepareResult(reused = false, bytes = ModelCatalog.EXTRACTED_BYTES)
        } catch (e: ModelInstallException) {
            deleteRecursively(staging)
            throw e
        } catch (e: IOException) {
            deleteRecursively(staging)
            throw ModelInstallException(
                "Could not unpack the built-in AI models: ${e.message ?: "storage error"}. " +
                    "Free up space and tap Retry model setup.",
                e
            )
        } catch (e: RuntimeException) {
            deleteRecursively(staging)
            throw ModelInstallException(
                "Could not unpack the built-in AI models: ${e.message ?: "storage error"}. " +
                    "Free up space and tap Retry model setup.",
                e
            )
        }
    }

    /** Copies one bundled file to a temp file, verifies size and SHA-256, then renames it. */
    private fun extractPlain(f: ModelCatalog.BundledFile) {
        val dest = File(staging, f.relPath)
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        dest.parentFile?.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            source.open(f.assetPath).use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > f.bytes) {
                            throw ModelInstallException(
                                "The bundled model file ${dest.name} is larger than expected. " +
                                    "Reinstall For Mom to restore it."
                            )
                        }
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (e: ModelInstallException) {
            tmp.delete()
            throw e
        } catch (e: IOException) {
            tmp.delete()
            throw ModelInstallException(
                "The bundled model file ${dest.name} could not be read. " +
                    "Reinstall For Mom to restore it.",
                e
            )
        }

        if (total != f.bytes || !hex(digest.digest()).equals(f.sha256, ignoreCase = true)) {
            tmp.delete()
            throw ModelInstallException(
                "The bundled model file ${dest.name} is damaged (checksum mismatch). " +
                    "Reinstall For Mom to restore it."
            )
        }
        if (!tmp.renameTo(dest)) {
            tmp.delete()
            throw ModelInstallException("Could not save the built-in model file ${dest.name}. Free up space and tap Retry model setup.")
        }
    }

    /** Verifies and extracts the bundled Persian voice archive into the staging folder. */
    private fun extractTts() {
        val archive = ModelCatalog.TTS_ARCHIVE
        val tmpTar = File(staging, ".tts-archive.tmp")
        val destDir = File(staging, ModelCatalog.TTS_DIR)
        try {
            // 1. Copy the archive while checking its SHA-256 and size.
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            try {
                source.open(archive.assetPath).use { input ->
                    FileOutputStream(tmpTar).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > archive.bytes) {
                                throw ModelInstallException(
                                    "The bundled Persian voice archive is larger than expected. " +
                                        "Reinstall For Mom to restore it."
                                )
                            }
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                }
            } catch (e: IOException) {
                throw ModelInstallException(
                    "The bundled Persian voice archive could not be read. " +
                        "Reinstall For Mom to restore it.",
                    e
                )
            }
            if (total != archive.bytes || !hex(digest.digest()).equals(archive.sha256, ignoreCase = true)) {
                throw ModelInstallException(
                    "The bundled Persian voice archive is damaged (checksum mismatch). " +
                        "Reinstall For Mom to restore it."
                )
            }

            // 2. Extract every file through a temp file and rename it into place.
            deleteRecursively(destDir)
            if (!destDir.mkdirs()) {
                throw ModelInstallException("Could not create the Persian voice folder. Free up space and tap Retry model setup.")
            }
            val rootPath = destDir.canonicalPath + File.separator
            val prefix = ModelCatalog.TTS_ARCHIVE_PREFIX
            var files = 0
            var bytes = 0L
            try {
                FileInputStream(tmpTar).use { fis ->
                    BZip2CompressorInputStream(BufferedInputStream(fis, 64 * 1024), true).use { bz ->
                        TarArchiveInputStream(bz).use { tar ->
                            while (true) {
                                val entry = tar.nextEntry ?: break
                                if (entry.isDirectory || entry.isSymbolicLink || entry.isLink) continue
                                val name = entry.name
                                if (!name.startsWith(prefix)) continue
                                val rel = name.removePrefix(prefix)
                                if (rel.isEmpty()) continue
                                val outFile = File(destDir, rel)
                                if (!outFile.canonicalPath.startsWith(rootPath)) {
                                    throw ModelInstallException("The bundled Persian voice archive contains an unsafe path. Reinstall For Mom to restore it.")
                                }
                                outFile.parentFile?.mkdirs()
                                val part = File(outFile.parentFile, outFile.name + ".tmp")
                                try {
                                    FileOutputStream(part).use { out ->
                                        val buf = ByteArray(64 * 1024)
                                        while (true) {
                                            val n = tar.read(buf)
                                            if (n < 0) break
                                            out.write(buf, 0, n)
                                        }
                                    }
                                    if (!part.renameTo(outFile)) {
                                        throw ModelInstallException("Could not save the Persian voice file ${outFile.name}. Free up space and tap Retry model setup.")
                                    }
                                } finally {
                                    if (part.exists()) part.delete()
                                }
                                files++
                                bytes += outFile.length()
                            }
                        }
                    }
                }
            } catch (e: ModelInstallException) {
                throw e
            } catch (e: IOException) {
                throw ModelInstallException(
                    "The bundled Persian voice archive could not be unpacked. " +
                        "Reinstall For Mom to restore it.",
                    e
                )
            }

            // 3. Verify the extracted files.
            if (files == 0 || bytes != ModelCatalog.TTS_EXTRACTED_BYTES) {
                throw ModelInstallException(
                    "The bundled Khadijah Persian voice files failed verification after unpacking. " +
                        "Reinstall For Mom to restore them."
                )
            }
            if (!ModelCatalog.ttsDirReady(destDir) ||
                !sha256(File(destDir, ModelCatalog.TTS_MODEL_FILE)).equals(ModelCatalog.TTS_MODEL_SHA256, ignoreCase = true) ||
                !sha256(File(destDir, ModelCatalog.TTS_VOCODER_FILE)).equals(ModelCatalog.TTS_VOCODER_SHA256, ignoreCase = true) ||
                !sha256(File(destDir, "tokens.txt")).equals(ModelCatalog.TTS_TOKENS_SHA256, ignoreCase = true)
            ) {
                throw ModelInstallException(
                    "The bundled Persian voice failed verification after unpacking. " +
                        "Reinstall For Mom to restore it."
                )
            }
        } finally {
            if (tmpTar.exists()) tmpTar.delete()
        }
    }

    private fun writeMarker(dir: File) {
        val marker = File(dir, MARKER)
        val tmp = File(dir, MARKER + ".tmp")
        tmp.writeText("format=$FORMAT\nfingerprint=${ModelCatalog.bundledFingerprint()}\n")
        if (!tmp.renameTo(marker)) {
            tmp.delete()
            throw ModelInstallException("Could not save the model readiness marker. Free up space and tap Retry model setup.")
        }
    }

    private fun markerMatches(dir: File): Boolean {
        val marker = File(dir, MARKER)
        if (!marker.isFile) return false
        return try {
            val lines = marker.readLines()
            lines.contains("format=$FORMAT") &&
                lines.any { it == "fingerprint=${ModelCatalog.bundledFingerprint()}" }
        } catch (e: IOException) {
            false
        }
    }

    /** Swaps the fully verified staging folder into place, then removes the previous copy. */
    private fun publish() {
        deleteRecursively(old)
        if (root.exists() && !root.renameTo(old)) {
            throw ModelInstallException("Could not replace the old model folder. Close For Mom and tap Retry model setup.")
        }
        if (!staging.renameTo(root)) {
            if (old.exists()) old.renameTo(root)
            throw ModelInstallException("Could not finish model setup. Free up space and tap Retry model setup.")
        }
        deleteRecursively(old)
    }

    companion object {
        const val MARKER = ".bundled-ready"
        const val FORMAT = 1
        private const val MIN_FREE_EXTRA = 24L * 1024 * 1024

        fun formatMb(bytes: Long): String =
            String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))

        internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

        internal fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(1024 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return hex(md.digest())
        }

        internal fun deleteRecursively(f: File) {
            if (f.isDirectory && !f.deleteRecursively()) {
                // best effort; the next run cleans it again
            } else if (f.exists()) {
                f.delete()
            }
        }
    }
}
