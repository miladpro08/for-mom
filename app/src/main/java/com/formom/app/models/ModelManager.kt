package com.formom.app.models

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Downloads, extracts and validates all models. After [install] succeeds the app
 * needs no network at all.
 *
 * TinyASR models are downloaded as .gz files, checked against their SHA-256 and
 * decompressed on the phone. Existing final files are kept, so a second run
 * downloads nothing. A dropped connection resumes from a .part file. Whisper
 * files left by For Mom 1.0.x are removed.
 */
object ModelManager {
    private const val TAG = "ModelManager"
    private const val MIN_FREE_EXTRA = 300L * 1024 * 1024
    private const val MAX_ATTEMPTS = 5
    private const val MAX_REDIRECTS = 6
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    /** HTTP error status; the downloader uses the code to decide whether a retry can help. */
    private class HttpStatusException(val code: Int, message: String) : IOException(message)

    data class Part(val id: String, val title: String, val bytes: Long, val ready: Boolean)
    data class Status(val parts: List<Part>, val totalBytes: Long, val missingBytes: Long, val ready: Boolean)

    fun modelsDir(context: Context): File = File(context.filesDir, "models")

    fun status(context: Context): Status {
        val root = modelsDir(context)
        val parts = listOf(
            Part("tinyasr", "TinyASR speech recognition (English + Persian)", ModelCatalog.TINYASR_GZ_BYTES, ModelCatalog.tinyAsrReady(root)),
            Part("vad", "Voice activity detection", ModelCatalog.VAD_BYTES, ModelCatalog.vadReady(root)),
            Part("tts", "Persian voice", ModelCatalog.TTS_TAR_BYTES, ModelCatalog.ttsReady(root)),
            Part("mt", "English → Persian translation", ModelCatalog.MT_FILES.sumOf { it.bytes }, ModelCatalog.mtReady(root))
        )
        val total = parts.sumOf { it.bytes }
        val missing = parts.filter { !it.ready }.sumOf { it.bytes }
        return Status(parts, total, missing, parts.all { it.ready })
    }

    fun formatMb(bytes: Long): String = String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))

    /**
     * Removes Whisper model files and archives left by For Mom 1.0.x. Safe to call
     * at any time; the TinyASR models are not touched.
     */
    fun removeObsoleteFiles(context: Context) {
        val root = modelsDir(context)
        val obsolete = listOf(
            File(root, ModelCatalog.LEGACY_WHISPER_DIR),
            File(root, ".tmp-whisper"),
            File(root, ".tmp-whisper.gz"),
            File(context.cacheDir, "whisper-tiny.tar.bz2"),
            File(context.cacheDir, "whisper-tiny.tar.bz2.part")
        )
        for (f in obsolete) {
            if (f.exists()) {
                if (!f.deleteRecursively()) Log.w(TAG, "Could not delete obsolete ${f.absolutePath}")
                else Log.i(TAG, "Removed obsolete Whisper data: ${f.absolutePath}")
            }
        }
    }

    /**
     * Installs every missing part. [onProgress] is called on the IO dispatcher.
     * Throws [IOException] with a user-readable message on network or disk errors.
     */
    suspend fun install(
        context: Context,
        onProgress: (doneBytes: Long, totalBytes: Long, label: String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val root = modelsDir(context)
        root.mkdirs()
        removeObsoleteFiles(context)
        val st = status(context)
        if (st.ready) {
            onProgress(st.totalBytes, st.totalBytes, "All models are installed.")
            return@withContext
        }
        val free = root.usableSpace
        if (free < st.missingBytes + MIN_FREE_EXTRA) {
            throw IOException(
                "Not enough free storage. Need about " +
                    formatMb(st.missingBytes + MIN_FREE_EXTRA) + " free, but only " +
                    formatMb(free) + " is available."
            )
        }

        var completed = 0L
        val total = st.totalBytes
        fun progress(done: Long, label: String) = onProgress((completed + done).coerceAtMost(total), total, label)

        // 1. TinyASR: recognizer model, Silero VAD, language ID, paragraph model
        if (!ModelCatalog.tinyAsrReady(root)) {
            val tmp = File(root, ".tmp-tinyasr")
            deleteIfExists(tmp)
            var tinyDone = 0L
            for (f in ModelCatalog.TINYASR_FILES) {
                val dest = File(tmp, f.fileName)
                downloadGzVerified(context, f) { partDone ->
                    val shown = (tinyDone + partDone).coerceAtMost(ModelCatalog.TINYASR_GZ_BYTES)
                    progress(
                        shown,
                        "TinyASR model — downloading ${percent(shown, ModelCatalog.TINYASR_GZ_BYTES)}"
                    )
                }
                progress(
                    (tinyDone + f.gzBytes).coerceAtMost(ModelCatalog.TINYASR_GZ_BYTES),
                    "TinyASR — unpacking ${f.fileName}…"
                )
                gunzipVerified(File(context.cacheDir, f.gzName), dest, f.bytes)
                tinyDone += f.gzBytes
            }
            if (!ModelCatalog.tinyAsrDirReady(tmp)) {
                deleteIfExists(tmp)
                throw IOException("The TinyASR model files are incomplete. Please try again.")
            }
            replaceDir(tmp, File(root, ModelCatalog.TINYASR_DIR))
        }
        completed += ModelCatalog.TINYASR_GZ_BYTES
        onProgress(completed, total, "TinyASR ready")

        // 2. Silero VAD (sherpa-onnx) for the file-dubbing segmenter
        if (!ModelCatalog.vadReady(root)) {
            val dest = ModelCatalog.file(root, ModelCatalog.VAD_PATH)
            deleteIfExists(dest)
            downloadAny(listOf(ModelCatalog.URL_VAD), dest, ModelCatalog.VAD_BYTES) { done ->
                progress(done, "Voice detector — downloading ${percent(done, ModelCatalog.VAD_BYTES)}")
            }
            if (!ModelCatalog.vadReady(root)) throw IOException("Voice detector download was incomplete. Please try again.")
        }
        completed += ModelCatalog.VAD_BYTES
        onProgress(completed, total, "Voice detector ready")

        // 3. Persian Piper voice (archive with espeak-ng-data)
        if (!ModelCatalog.ttsReady(root)) {
            val tar = File(context.cacheDir, "vits-piper-fa.tar.bz2")
            try {
                downloadAny(listOf(ModelCatalog.URL_TTS), tar, ModelCatalog.TTS_TAR_BYTES) { done ->
                    progress(done, "Persian voice — downloading ${percent(done, ModelCatalog.TTS_TAR_BYTES)}")
                }
                progress(ModelCatalog.TTS_TAR_BYTES, "Persian voice — extracting…")
                val tmp = File(root, ".tmp-tts")
                extractTarBz2(tar, tmp) { name ->
                    if (name.startsWith(ModelCatalog.TTS_ARCHIVE_PREFIX)) {
                        name.removePrefix(ModelCatalog.TTS_ARCHIVE_PREFIX).takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                }
                if (!ModelCatalog.ttsDirReady(tmp)) throw IOException("The Persian voice archive was not valid. Please try the download again.")
                val ttsParent = File(root, "tts").apply { mkdirs() }
                val target = File(ttsParent, "vits-piper-fa_IR-gyro-medium-int8")
                deleteIfExists(target)
                if (!tmp.renameTo(target)) throw IOException("Could not move the Persian voice into place.")
                if (!ModelCatalog.ttsReady(root)) throw IOException("The Persian voice files are incomplete.")
            } finally {
                tar.delete()
            }
        }
        completed += ModelCatalog.TTS_TAR_BYTES
        onProgress(completed, total, "Persian voice ready")

        // 4. Translation model files
        var mtDone = 0L
        for (f in ModelCatalog.MT_FILES) {
            val dest = ModelCatalog.file(root, f.relPath)
            if (!(dest.isFile && dest.length() == f.bytes)) {
                deleteIfExists(dest)
                downloadAny(f.urls, dest, f.bytes) { done ->
                    progress(mtDone + done, "Translator — downloading ${percent(done, f.bytes)}")
                }
                if (!(dest.isFile && dest.length() == f.bytes)) throw IOException("Translator download was incomplete. Please try again.")
            }
            mtDone += f.bytes
            progress(mtDone, "Translator ${percent(mtDone, ModelCatalog.MT_FILES.sumOf { it.bytes })}")
        }
        completed += mtDone
        onProgress(total, total, "All models are ready.")

        if (!ModelCatalog.isReady(root)) throw IOException("Some model files are missing after installation. Please try again.")
        Log.i(TAG, "All models installed in ${root.absolutePath}")
    }

    /**
     * Downloads one gzipped TinyASR file, verifies its SHA-256, then decompresses it
     * into [dest] and checks the uncompressed size. A damaged download is deleted and
     * tried once more; the decompressed file only appears after every check passes.
     */
    private fun downloadGzVerified(
        context: Context,
        f: ModelCatalog.GzFile,
        onPartBytes: (Long) -> Unit
    ) {
        val gz = File(context.cacheDir, f.gzName)
        val part = File(gz.parentFile, gz.name + ".part")
        var lastError: IOException? = null
        for (attempt in 1..2) {
            try {
                downloadAny(f.urls, gz, f.gzBytes) { done -> onPartBytes(done.coerceAtMost(f.gzBytes)) }
                val digest = sha256(gz)
                if (digest.equals(f.sha256, ignoreCase = true)) {
                    onPartBytes(f.gzBytes)
                    return
                }
                Log.w(TAG, "Checksum mismatch for ${f.fileName} (attempt $attempt): $digest")
                deleteIfExists(gz)
                deleteIfExists(part)
                lastError = IOException("The ${f.fileName} download was damaged (checksum mismatch). Please try again.")
            } catch (e: IOException) {
                lastError = e
                deleteIfExists(gz)
                deleteIfExists(part)
                if (attempt < 2) sleepBeforeRetry(attempt + 1) else throw e
            }
        }
        throw lastError ?: IOException("Download failed for ${f.fileName}. Please try again.")
    }

    /** Decompresses [gz] to [dest]. The gzip CRC is checked by [GZIPInputStream]. */
    private fun gunzipVerified(gz: File, dest: File, expectedBytes: Long) {
        dest.parentFile?.mkdirs()
        var total = 0L
        try {
            GZIPInputStream(FileInputStream(gz), 64 * 1024).use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > expectedBytes) throw IOException("Unpacked file is larger than expected.")
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (e: IOException) {
            deleteIfExists(dest)
            deleteIfExists(gz)
            throw IOException("Could not unpack the model file ${dest.name}: ${e.message}")
        }
        gz.delete()
        if (total != expectedBytes) {
            deleteIfExists(dest)
            throw IOException("The unpacked model file ${dest.name} is incomplete. Please try again.")
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun percent(done: Long, total: Long): String {
        if (total <= 0) return ""
        val p = (done * 100 / total).coerceIn(0, 100)
        return "$p%"
    }

    private fun deleteIfExists(f: File) {
        if (f.exists() && !f.deleteRecursively()) Log.w(TAG, "Could not delete ${f.absolutePath}")
    }

    private fun replaceDir(tmp: File, target: File) {
        deleteIfExists(target)
        target.parentFile?.mkdirs()
        if (!tmp.renameTo(target)) throw IOException("Could not move model files into place.")
    }

    private fun openConnection(url: String, rangeStart: Long): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 30_000
        conn.readTimeout = 60_000
        // Redirects are followed by hand so 308 (used by mirrors) works on every Android version.
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", "for-mom/1.1 (Android)")
        if (rangeStart > 0) conn.setRequestProperty("Range", "bytes=$rangeStart-")
        return conn
    }

    private fun connectFollowingRedirects(url: String, rangeStart: Long): HttpURLConnection {
        var current = url
        var redirects = 0
        while (true) {
            val conn = openConnection(current, rangeStart)
            val code = conn.responseCode
            if (code in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrEmpty() || redirects >= MAX_REDIRECTS) {
                    throw IOException("Download failed (HTTP $code). Check your internet connection and try again.")
                }
                current = URL(URL(current), location).toString()
                redirects++
                continue
            }
            return conn
        }
    }

    /**
     * Downloads [dest] from the first URL in [urls] that works. Each URL is tried
     * up to [MAX_ATTEMPTS] times; a dropped connection resumes from the .part file.
     */
    private fun downloadAny(urls: List<String>, dest: File, expectedBytes: Long, onPartBytes: (Long) -> Unit) {
        var lastError: IOException? = null
        for (url in urls) {
            var attempt = 0
            while (attempt < MAX_ATTEMPTS) {
                attempt++
                try {
                    download(url, dest, expectedBytes, onPartBytes)
                    return
                } catch (e: HttpStatusException) {
                    lastError = e
                    Log.w(TAG, "Download failed (HTTP ${e.code}) from $url (attempt $attempt)")
                    // 4xx (except 408/429) means this source is not usable: try the next source.
                    if (e.code == 408 || e.code == 429 || e.code >= 500) sleepBeforeRetry(attempt) else break
                } catch (e: IOException) {
                    lastError = e
                    Log.w(TAG, "Download attempt $attempt failed from $url: ${e.message}")
                    sleepBeforeRetry(attempt)
                }
            }
        }
        throw IOException(lastError?.message ?: "Download failed. Check your internet connection and try again.")
    }

    private fun sleepBeforeRetry(attempt: Int) {
        try {
            Thread.sleep(minOf(4000L, 500L * attempt))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun download(url: String, dest: File, expectedBytes: Long, onPartBytes: (Long) -> Unit) {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        var have = if (part.isFile) part.length() else 0L
        if (have > expectedBytes) {
            part.delete()
            have = 0
        }

        var conn = connectFollowingRedirects(url, have)
        var code = conn.responseCode
        if (code == 416) {
            conn.disconnect()
            part.delete()
            have = 0
            conn = connectFollowingRedirects(url, 0)
            code = conn.responseCode
        }
        if (code == 200) have = 0 // server ignored the range request: start over
        if (code != 200 && code != 206) {
            conn.disconnect()
            throw HttpStatusException(code, "Download failed (HTTP $code). Check your internet connection and try again.")
        }
        try {
            conn.inputStream.use { input ->
                FileOutputStream(part, have > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = have
                    onPartBytes(total)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        onPartBytes(total)
                        if (total > expectedBytes + 4096) throw IOException("Download is larger than expected. Please try again.")
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (part.length() != expectedBytes) {
            throw IOException(
                "Download stopped early (${part.length()} of $expectedBytes bytes). " +
                    "Keep the screen open and try again."
            )
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw IOException("Could not save ${dest.name}.")
    }

    /**
     * Extracts a .tar.bz2 archive into [tmpDir]. [mapEntry] returns the relative
     * output path for an archive entry, or null to skip it.
     */
    private fun extractTarBz2(tarFile: File, tmpDir: File, mapEntry: (String) -> String?) {
        deleteIfExists(tmpDir)
        if (!tmpDir.mkdirs()) throw IOException("Could not create a temporary folder for models.")
        val rootPath = tmpDir.canonicalPath + File.separator
        try {
            FileInputStream(tarFile).use { fis ->
                BZip2CompressorInputStream(BufferedInputStream(fis), true).use { bz ->
                    TarArchiveInputStream(bz).use { tar ->
                        while (true) {
                            val entry = tar.nextEntry ?: break
                            if (entry.isDirectory || entry.isSymbolicLink || entry.isLink) continue
                            val rel = mapEntry(entry.name) ?: continue
                            val outFile = File(tmpDir, rel)
                            if (!outFile.canonicalPath.startsWith(rootPath)) {
                                throw IOException("Unsafe path in model archive.")
                            }
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { out -> tar.copyTo(out, 64 * 1024) }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            deleteIfExists(tmpDir)
            throw IOException("Could not extract the model archive: ${e.message}")
        }
    }
}
