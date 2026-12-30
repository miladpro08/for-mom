package com.formom.app.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

/**
 * The bundled model catalog is the single source of truth for file names, sizes and
 * SHA-256 checksums that the installer verifies. These checks make sure the folder checks
 * used on the staging folder and on later launches look for the files at the right paths
 * and sizes, and that every bundled asset is pinned by a SHA-256.
 */
class ModelCatalogTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun sparse(file: java.io.File, size: Long) {
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(size) }
    }

    private fun writeTinyAsr(dir: java.io.File) {
        for (f in ModelCatalog.TINYASR_FILES) {
            sparse(java.io.File(dir, f.assetPath.substringAfterLast('/')), f.bytes)
        }
    }

    @Test
    fun tinyAsrFolderIsReadyWithAllFiles() {
        val dir = temp.newFolder("tinyasr-tmp")
        writeTinyAsr(dir)

        assertTrue(ModelCatalog.tinyAsrDirReady(dir))
        assertFalse(ModelCatalog.tinyAsrReady(temp.root))
    }

    @Test
    fun tinyAsrFilesInsideSubfolderAreReady() {
        val root = temp.newFolder("root")
        val dir = java.io.File(root, ModelCatalog.TINYASR_DIR)
        writeTinyAsr(dir)

        assertTrue(ModelCatalog.tinyAsrReady(root))
        assertFalse(ModelCatalog.isReady(root))
    }

    @Test
    fun tinyAsrWrongSizeIsNotReady() {
        val dir = temp.newFolder("tinyasr-bad")
        writeTinyAsr(dir)
        val model = java.io.File(dir, ModelCatalog.TINYASR_MODEL_FILE)
        RandomAccessFile(model, "rw").use { it.setLength(ModelCatalog.TINYASR_MODEL_BYTES - 1) }

        assertFalse(ModelCatalog.tinyAsrDirReady(dir))
    }

    @Test
    fun ttsFolderIsReadyWithFlatFiles() {
        val dir = temp.newFolder("tts-tmp")
        sparse(java.io.File(dir, ModelCatalog.TTS_MODEL_FILE), ModelCatalog.TTS_MODEL_BYTES)
        sparse(java.io.File(dir, ModelCatalog.TTS_VOCODER_FILE), ModelCatalog.TTS_VOCODER_BYTES)
        sparse(java.io.File(dir, "tokens.txt"), ModelCatalog.TTS_TOKENS_BYTES)
        val faDict = java.io.File(java.io.File(dir, "espeak-ng-data"), "fa_dict")
        faDict.parentFile?.mkdirs()
        faDict.writeText("fa")

        assertTrue(ModelCatalog.ttsDirReady(dir))

        faDict.delete()
        assertFalse(ModelCatalog.ttsDirReady(dir))
    }

    @Test
    fun everyBundledAssetIsPinnedBySizeAndSha256() {
        val paths = ModelCatalog.bundledAssetPaths()
        assertEquals("bundled asset list must not contain duplicates", paths.size, paths.toSet().size)
        assertTrue(paths.all { it.startsWith(ModelCatalog.ASSET_DIR + "/") })

        for (f in ModelCatalog.TINYASR_FILES) {
            assertTrue(f.relPath, Regex("[0-9a-f]{64}").matches(f.sha256))
            assertTrue(f.relPath, f.bytes > 0)
            assertTrue(f.assetPath, f.assetPath.startsWith(ModelCatalog.TINYASR_ASSET_DIR + "/"))
            assertTrue(f.assetPath, f.assetPath.endsWith("/" + f.assetPath.substringAfterLast('/')))
            val name = f.assetPath.substringAfterLast('/')
            assertEquals("$name must be stored in the tinyasr folder", "${ModelCatalog.TINYASR_DIR}/$name", f.relPath)
        }
        val tinyNames = ModelCatalog.TINYASR_FILES.map { it.assetPath.substringAfterLast('/') }.toSet()
        assertEquals(setOf("en-fa.tzf", "silero_vad.onnx", "tinylid.bin", "tinypar.tpar"), tinyNames)

        assertTrue(Regex("[0-9a-f]{64}").matches(ModelCatalog.VAD_FILE.sha256))
        assertTrue(Regex("[0-9a-f]{64}").matches(ModelCatalog.TTS_ARCHIVE.sha256))
        assertTrue(Regex("[0-9a-f]{64}").matches(ModelCatalog.TTS_MODEL_SHA256))
        assertTrue(Regex("[0-9a-f]{64}").matches(ModelCatalog.TTS_TOKENS_SHA256))
        assertTrue(ModelCatalog.TTS_ARCHIVE.assetPath.endsWith(".tar.bz2"))
        assertEquals(5, ModelCatalog.MT_FILES.size)
        for (f in ModelCatalog.MT_FILES) {
            assertTrue(f.relPath, Regex("[0-9a-f]{64}").matches(f.sha256))
            assertTrue(f.bytes > 0)
        }
        assertEquals(
            ModelCatalog.TINYASR_FILES.sumOf { it.bytes } + ModelCatalog.VAD_BYTES +
                ModelCatalog.TTS_TAR_BYTES + ModelCatalog.MT_FILES.sumOf { it.bytes },
            ModelCatalog.BUNDLED_ASSET_BYTES
        )
        assertTrue(
            ModelCatalog.EXTRACTED_BYTES > ModelCatalog.BUNDLED_ASSET_BYTES
        )
    }

    @Test
    fun bundledFingerprintIsStableSha256() {
        val a = ModelCatalog.bundledFingerprint()
        val b = ModelCatalog.bundledFingerprint()
        assertTrue(Regex("[0-9a-f]{64}").matches(a))
        assertEquals(a, b)
        assertTrue(ModelCatalog.TINYASR_COMMIT == "ded454fb883c967cbb970a866170ada4b7f85fc9")
    }
}
