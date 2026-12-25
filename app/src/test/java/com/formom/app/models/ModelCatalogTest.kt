package com.formom.app.models

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

/**
 * The download step extracts each archive into a temp folder that then becomes
 * the final model folder. These checks make sure the folder checks used on the
 * temp folder look for the files at the right paths.
 */
class ModelCatalogTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun sparse(file: java.io.File, size: Long) {
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(size) }
    }

    @Test
    fun whisperFolderIsReadyWithFlatFiles() {
        val dir = temp.newFolder("whisper-tmp")
        sparse(java.io.File(dir, ModelCatalog.WHISPER_ENCODER_FILE), ModelCatalog.WHISPER_ENCODER_BYTES)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_DECODER_FILE), ModelCatalog.WHISPER_DECODER_BYTES)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_TOKENS_FILE), ModelCatalog.WHISPER_TOKENS_BYTES)

        assertTrue(ModelCatalog.whisperDirReady(dir))
        assertFalse(ModelCatalog.whisperReady(temp.root))
    }

    @Test
    fun whisperFilesInsideWhisperSubfolderAreReady() {
        val root = temp.newFolder("root")
        val dir = java.io.File(root, ModelCatalog.WHISPER_DIR)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_ENCODER_FILE), ModelCatalog.WHISPER_ENCODER_BYTES)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_DECODER_FILE), ModelCatalog.WHISPER_DECODER_BYTES)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_TOKENS_FILE), ModelCatalog.WHISPER_TOKENS_BYTES)

        assertTrue(ModelCatalog.whisperReady(root))
    }

    @Test
    fun whisperWrongSizeIsNotReady() {
        val dir = temp.newFolder("whisper-bad")
        sparse(java.io.File(dir, ModelCatalog.WHISPER_ENCODER_FILE), ModelCatalog.WHISPER_ENCODER_BYTES)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_DECODER_FILE), ModelCatalog.WHISPER_DECODER_BYTES - 1)
        sparse(java.io.File(dir, ModelCatalog.WHISPER_TOKENS_FILE), ModelCatalog.WHISPER_TOKENS_BYTES)

        assertFalse(ModelCatalog.whisperDirReady(dir))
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
    fun everyModelFileHasAtLeastOneUrl() {
        assertTrue(ModelCatalog.WHISPER_FILES.all { it.urls.isNotEmpty() && it.urls.all { u -> u.startsWith("https://") } })
        assertTrue(ModelCatalog.MT_FILES.all { it.urls.size >= 2 && it.urls.all { u -> u.startsWith("https://") } })
        assertTrue(ModelCatalog.WHISPER_FILES.sumOf { it.bytes } ==
            ModelCatalog.WHISPER_ENCODER_BYTES + ModelCatalog.WHISPER_DECODER_BYTES + ModelCatalog.WHISPER_TOKENS_BYTES)
    }
}
