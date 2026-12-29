package com.formom.app.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

/**
 * The download step unpacks each gzipped TinyASR file into a temp folder that then
 * becomes the final model folder. These checks make sure the folder checks used on
 * the temp folder look for the files at the right paths and sizes.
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
            sparse(java.io.File(dir, f.fileName), f.bytes)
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
        java.io.File(dir, "tokens.txt").writeText("a".repeat(1000))
        val faDict = java.io.File(java.io.File(dir, "espeak-ng-data"), "fa_dict")
        faDict.parentFile?.mkdirs()
        faDict.writeText("fa")

        assertTrue(ModelCatalog.ttsDirReady(dir))

        faDict.delete()
        assertFalse(ModelCatalog.ttsDirReady(dir))
    }

    @Test
    fun everyModelFileHasAtLeastOneHttpsUrl() {
        assertTrue(ModelCatalog.TINYASR_FILES.all { it.urls.isNotEmpty() && it.urls.all { u -> u.startsWith("https://") } })
        assertTrue(ModelCatalog.TINYASR_FILES.all { it.urls.any { u -> u.contains(ModelCatalog.TINYASR_COMMIT) } })
        assertTrue(ModelCatalog.MT_FILES.all { it.urls.size >= 2 && it.urls.all { u -> u.startsWith("https://") } })
        assertEquals(
            ModelCatalog.TINYASR_FILES.sumOf { it.gzBytes },
            ModelCatalog.TINYASR_MODEL_GZ_BYTES + ModelCatalog.TINYASR_VAD_GZ_BYTES +
                ModelCatalog.TINYASR_LID_GZ_BYTES + ModelCatalog.TINYASR_PARA_GZ_BYTES
        )
        assertTrue(ModelCatalog.TINYASR_GZ_BYTES < ModelCatalog.TINYASR_FILES.sumOf { it.bytes })
    }

    @Test
    fun tinyAsrChecksumsAreSha256() {
        for (f in ModelCatalog.TINYASR_FILES) {
            assertTrue(f.fileName, Regex("[0-9a-f]{64}").matches(f.sha256))
            assertTrue(f.fileName, f.gzBytes > 0 && f.bytes > f.gzBytes)
        }
        val names = ModelCatalog.TINYASR_FILES.map { it.fileName }.toSet()
        assertTrue(names.contains("en-fa.tzf"))
        assertTrue(names.contains("silero_vad.onnx"))
        assertTrue(names.contains("tinylid.bin"))
    }
}
