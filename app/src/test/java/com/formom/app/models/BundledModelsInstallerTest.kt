package com.formom.app.models

import com.formom.app.OfflineGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Offline tests of the first-launch model setup. The bundled assets in
 * `app/src/main/assets/models` are the real APK assets; no network is used (remote sockets are
 * blocked by [OfflineGuard]).
 */
class BundledModelsInstallerTest {
    @get:Rule
    val temp = TemporaryFolder()

    companion object {
        @JvmStatic
        @BeforeClass
        fun blockNetwork() {
            OfflineGuard.install()
        }

        private fun assetsDir(): File {
            val configured = System.getProperty("bundled.models.dir").orEmpty()
            val dir = if (configured.isNotBlank()) File(configured) else File("src/main/assets/models")
            assertTrue(
                "Bundled model assets are missing at ${dir.absolutePath}. " +
                    "The build must stage them into app/src/main/assets/models before tests run.",
                dir.isDirectory
            )
            return dir
        }
    }

    /** Asset source backed by a folder with the same layout as `assets/models`. */
    private class FileAssetSource(
        private val assetsDir: File,
        private val corrupt: String? = null,
        private val missing: String? = null,
        private val assetsUnavailable: Boolean = false
    ) : BundledAssetSource {
        override fun exists(assetPath: String): Boolean =
            !assetsUnavailable && assetPath != missing && fileFor(assetPath).isFile

        override fun open(assetPath: String): InputStream {
            if (assetsUnavailable) throw FileNotFoundException("Assets are not read on a later launch")
            val stream = FileInputStream(fileFor(assetPath))
            return if (assetPath == corrupt) FlippingStream(stream) else stream
        }

        private fun fileFor(assetPath: String): File =
            File(assetsDir, assetPath.removePrefix(ModelCatalog.ASSET_DIR + "/"))
    }

    /** Flips one byte so a checksum check must fail. */
    private class FlippingStream(inner: InputStream) : FilterInputStream(inner) {
        private var flipped = false

        override fun read(): Int {
            val v = super.read()
            if (!flipped && v >= 0) {
                flipped = true
                return v xor 0x5A
            }
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0 && !flipped) {
                b[off + n / 2] = (b[off + n / 2].toInt() xor 0x5A).toByte()
                flipped = true
            }
            return n
        }
    }

    private class Dirs(val root: File, val staging: File, val old: File)

    private fun dirs(): Dirs {
        val base = temp.newFolder("files")
        return Dirs(
            root = File(base, "models"),
            staging = File(base, "models.staging"),
            old = File(base, "models.old")
        )
    }

    private fun installer(d: Dirs, source: BundledAssetSource) =
        BundledModelsInstaller(source = source, root = d.root, staging = d.staging, old = d.old)

    private fun assertThrowsModelError(block: () -> Unit): ModelInstallException {
        try {
            block()
        } catch (e: ModelInstallException) {
            return e
        }
        fail("Expected ModelInstallException")
        throw AssertionError("unreachable")
    }

    private fun totalFileBytes(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    @Test
    fun firstLaunchUnpacksAndVerifiesAllBundledModels() {
        val d = dirs()
        val installer = installer(d, FileAssetSource(assetsDir()))
        assertFalse("fresh install must not be ready", installer.isPrepared())

        val stages = ArrayList<String>()
        val result = installer.prepare { stages.add(it) }

        assertFalse("clean install must unpack the bundled models", result.reused)
        assertEquals(ModelCatalog.EXTRACTED_BYTES, result.bytes)
        assertTrue("first launch must end prepared", installer.isPrepared())
        assertTrue("status messages were not reported", stages.isNotEmpty())
        assertTrue("staging folder left behind", !d.staging.exists())
        assertTrue("old folder left behind", !d.old.exists())
        assertTrue("marker is missing", File(d.root, BundledModelsInstaller.MARKER).isFile)
        assertTrue("extracted size mismatch", totalFileBytes(d.root) == ModelCatalog.EXTRACTED_BYTES + File(d.root, BundledModelsInstaller.MARKER).length())

        // Spot-check the SHA-256 of every extracted model type.
        for (f in ModelCatalog.TINYASR_FILES) {
            val file = File(d.root, f.relPath)
            assertTrue(file.absolutePath, file.isFile)
            assertEquals("size ${f.relPath}", f.bytes, file.length())
            assertEquals("SHA-256 ${f.relPath}", f.sha256, BundledModelsInstaller.sha256(file))
        }
        assertEquals(ModelCatalog.VAD_SHA256, BundledModelsInstaller.sha256(File(d.root, ModelCatalog.VAD_PATH)))
        for (f in ModelCatalog.MT_FILES) {
            val file = File(d.root, f.relPath)
            assertEquals("SHA-256 ${f.relPath}", f.sha256, BundledModelsInstaller.sha256(file))
        }
        assertEquals(
            ModelCatalog.TTS_MODEL_SHA256,
            BundledModelsInstaller.sha256(File(d.root, ModelCatalog.TTS_MODEL))
        )
        assertEquals(
            ModelCatalog.TTS_TOKENS_SHA256,
            BundledModelsInstaller.sha256(File(d.root, ModelCatalog.TTS_TOKENS))
        )
        assertEquals(
            ModelCatalog.TTS_VOCODER_SHA256,
            BundledModelsInstaller.sha256(File(d.root, ModelCatalog.TTS_VOCODER))
        )
        assertTrue(File(d.root, "${ModelCatalog.TTS_ESPEAK_DIR}/fa_dict").isFile)
        assertTrue(ModelCatalog.isReady(d.root))
    }

    @Test
    fun laterLaunchReusesVerifiedLocalCopyWithoutReadingAssets() {
        val d = dirs()
        installer(d, FileAssetSource(assetsDir())).prepare()
        val model = File(d.root, ModelCatalog.TINYASR_MODEL)
        val modified = model.lastModified()
        val markerModified = File(d.root, BundledModelsInstaller.MARKER).lastModified()

        // A later launch: the APK assets are not opened at all, the local copy is reused.
        val later = installer(d, FileAssetSource(assetsDir(), assetsUnavailable = true))
        assertTrue(later.isPrepared())
        val stages = ArrayList<String>()
        val result = later.prepare { stages.add(it) }
        assertTrue("reuse must not run extraction steps: $stages", stages.all { it.contains("ready", ignoreCase = true) })

        assertTrue("later launch must reuse the local copy", result.reused)
        assertEquals(modified, model.lastModified())
        assertEquals(markerModified, File(d.root, BundledModelsInstaller.MARKER).lastModified())
        assertTrue(later.isPrepared())

        // A damaged local copy (missing file) is detected and needs setup again.
        File(d.root, ModelCatalog.VAD_PATH).delete()
        assertFalse(later.isPrepared())
    }

    @Test
    fun markerForDifferentCatalogIsNotTrusted() {
        val d = dirs()
        installer(d, FileAssetSource(assetsDir())).prepare()
        val marker = File(d.root, BundledModelsInstaller.MARKER)
        marker.writeText("format=1\nfingerprint=${"0".repeat(64)}\n")
        assertFalse(installer(d, FileAssetSource(assetsDir())).isPrepared())
    }

    @Test
    fun corruptedBundledAssetFailsCleanlyAndLocalRetryRecovers() {
        val d = dirs()
        val corrupted = "models/vad/silero_vad.onnx"
        val bad = installer(d, FileAssetSource(assetsDir(), corrupt = corrupted))
        val error = assertThrowsModelError { bad.prepare() }

        assertTrue("error should name the damaged file: ${error.message}", error.message.orEmpty().contains("silero_vad.onnx"))
        assertTrue("error should mention the checksum: ${error.message}", error.message.orEmpty().contains("checksum", ignoreCase = true))
        assertFalse("failed setup must not write the marker", File(d.root, BundledModelsInstaller.MARKER).exists())
        assertFalse(bad.isPrepared())
        assertFalse("failed setup must remove the staging folder", d.staging.exists())

        // Recovery without any download: a new attempt with the intact bundled asset succeeds.
        val good = installer(d, FileAssetSource(assetsDir()))
        val result = good.prepare()
        assertFalse(result.reused)
        assertTrue(good.isPrepared())
        assertEquals(ModelCatalog.VAD_SHA256, BundledModelsInstaller.sha256(File(d.root, ModelCatalog.VAD_PATH)))
    }

    @Test
    fun missingBundledAssetGivesMeaningfulError() {
        val d = dirs()
        val missing = "models/tinyasr/en-fa.tzf"
        val bad = installer(d, FileAssetSource(assetsDir(), missing = missing))
        val error = assertThrowsModelError { bad.prepare() }

        assertTrue("error should name the missing asset: ${error.message}", error.message.orEmpty().contains(missing))
        assertTrue("error should explain that the app build is incomplete: ${error.message}", error.message.orEmpty().contains("missing", ignoreCase = true))
        assertFalse("failed setup must not write the marker", File(d.root, BundledModelsInstaller.MARKER).exists())
        assertFalse(bad.isPrepared())
        assertFalse("failed setup must not leave a staging folder", d.staging.exists())
    }
}
