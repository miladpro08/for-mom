package com.formom.app.models

import java.io.File

/**
 * Everything known about the on-device models: where they come from, where they
 * are stored and how large they must be. Sizes, checksums and gzip integrity are
 * checked after download so a broken file is reported instead of failing later.
 */
object ModelCatalog {
    // TinyASR speech recognition: one INT4 model with English and Persian, from
    // upstream dkaraush/tinyasr pinned to the tested commit below.
    const val TINYASR_COMMIT = "ded454fb883c967cbb970a866170ada4b7f85fc9"
    const val TINYASR_DIR = "tinyasr"
    const val TINYASR_MODEL_FILE = "en-fa.tzf"
    const val TINYASR_VAD_FILE = "silero_vad.onnx"
    const val TINYASR_LID_FILE = "tinylid.bin"
    const val TINYASR_PARA_FILE = "tinypar.tpar"
    const val TINYASR_MODEL = "$TINYASR_DIR/$TINYASR_MODEL_FILE"
    const val TINYASR_VAD = "$TINYASR_DIR/$TINYASR_VAD_FILE"
    const val TINYASR_LID = "$TINYASR_DIR/$TINYASR_LID_FILE"
    const val TINYASR_PARA = "$TINYASR_DIR/$TINYASR_PARA_FILE"
    const val TINYASR_MODEL_BYTES = 34_619_127L
    const val TINYASR_MODEL_GZ_BYTES = 30_111_631L
    const val TINYASR_VAD_BYTES = 2_204_103L
    const val TINYASR_VAD_GZ_BYTES = 1_936_861L
    const val TINYASR_LID_BYTES = 4_443_098L
    const val TINYASR_LID_GZ_BYTES = 3_878_012L
    const val TINYASR_PARA_BYTES = 809_036L
    const val TINYASR_PARA_GZ_BYTES = 714_848L
    // SHA-256 of the downloaded .gz files (upstream model files, pinned commit).
    const val TINYASR_MODEL_SHA256 = "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411"
    const val TINYASR_VAD_SHA256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"
    const val TINYASR_LID_SHA256 = "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79"
    const val TINYASR_PARA_SHA256 = "e8b35212b43fd673de7fd86ced813fe44a2b126132a52b1c394d227e04917f4c"

    // Obsolete Whisper storage from For Mom 1.0.x; removed on update.
    const val LEGACY_WHISPER_DIR = "whisper"

    // Silero VAD for the segmenter used by file dubbing (sherpa-onnx, v4).
    const val VAD_PATH = "vad/silero_vad.onnx"
    const val VAD_BYTES = 643_854L

    // Persian Piper voice (gyro medium, int8) with espeak-ng data
    const val TTS_DIR = "tts/vits-piper-fa_IR-gyro-medium-int8"
    const val TTS_MODEL_FILE = "fa_IR-gyro-medium.onnx"
    const val TTS_MODEL = "$TTS_DIR/$TTS_MODEL_FILE"
    const val TTS_TOKENS = "$TTS_DIR/tokens.txt"
    const val TTS_ESPEAK_DIR = "$TTS_DIR/espeak-ng-data"
    const val TTS_TAR_BYTES = 20_964_438L
    const val TTS_MODEL_BYTES = 18_304_614L

    // English -> Persian Marian translation model (int8 ONNX)
    const val MT_DIR = "mt/marian-en-fa"
    const val MT_ENCODER = "$MT_DIR/encoder_model_quantized.onnx"
    const val MT_DECODER = "$MT_DIR/decoder_model_quantized.onnx"
    const val MT_DECODER_WITH_PAST = "$MT_DIR/decoder_with_past_model_quantized.onnx"
    const val MT_TOKENIZER_SOURCE = "$MT_DIR/tokenizer_source.json"
    const val MT_TOKENIZER_TARGET = "$MT_DIR/tokenizer_target.json"
    const val MT_ENCODER_BYTES = 35_626_929L
    const val MT_DECODER_BYTES = 42_330_508L
    const val MT_DECODER_WITH_PAST_BYTES = 39_118_564L
    const val MT_TOKENIZER_SOURCE_BYTES = 4_293_790L
    const val MT_TOKENIZER_TARGET_BYTES = 4_293_790L

    private const val URL_TINYASR_RAW =
        "https://raw.githubusercontent.com/dkaraush/tinyasr/$TINYASR_COMMIT/models"
    private const val URL_TINYASR_GITHUB =
        "https://github.com/dkaraush/tinyasr/raw/$TINYASR_COMMIT/models"
    const val URL_VAD =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
    const val URL_TTS =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-fa_IR-gyro-medium-int8.tar.bz2"
    const val URL_MT_BASE =
        "https://huggingface.co/omid1989ahmadi/marian-en-fa/resolve/main/onnx-int8"
    const val URL_MT_MIRROR_BASE =
        "https://hf-mirror.com/omid1989ahmadi/marian-en-fa/resolve/main/onnx-int8"

    const val TTS_ARCHIVE_PREFIX = "vits-piper-fa_IR-gyro-medium-int8/"

    /** One plain file to download; [urls] are tried in order (first is the main source). */
    data class DirectFile(val urls: List<String>, val relPath: String, val bytes: Long)

    /**
     * One gzipped TinyASR model file. [sha256] and [gzBytes] belong to the downloaded
     * archive; [bytes] is the size after decompression. The final file is stored at
     * [fileName] inside the tinyasr folder.
     */
    data class GzFile(
        val urls: List<String>,
        val fileName: String,
        val gzBytes: Long,
        val bytes: Long,
        val sha256: String
    ) {
        val gzName: String get() = "$fileName.gz"
        val relPath: String get() = "$TINYASR_DIR/$fileName"
    }

    private fun tinyAsrFile(fileName: String, gzBytes: Long, bytes: Long, sha256: String) = GzFile(
        urls = listOf("$URL_TINYASR_RAW/$fileName.gz", "$URL_TINYASR_GITHUB/$fileName.gz"),
        fileName = fileName,
        gzBytes = gzBytes,
        bytes = bytes,
        sha256 = sha256
    )

    val TINYASR_FILES = listOf(
        tinyAsrFile(TINYASR_MODEL_FILE, TINYASR_MODEL_GZ_BYTES, TINYASR_MODEL_BYTES, TINYASR_MODEL_SHA256),
        tinyAsrFile(TINYASR_VAD_FILE, TINYASR_VAD_GZ_BYTES, TINYASR_VAD_BYTES, TINYASR_VAD_SHA256),
        tinyAsrFile(TINYASR_LID_FILE, TINYASR_LID_GZ_BYTES, TINYASR_LID_BYTES, TINYASR_LID_SHA256),
        tinyAsrFile(TINYASR_PARA_FILE, TINYASR_PARA_GZ_BYTES, TINYASR_PARA_BYTES, TINYASR_PARA_SHA256)
    )

    val TINYASR_GZ_BYTES: Long = TINYASR_FILES.sumOf { it.gzBytes }

    private fun mtFile(name: String, relPath: String, bytes: Long) =
        DirectFile(listOf("$URL_MT_BASE/$name", "$URL_MT_MIRROR_BASE/$name"), relPath, bytes)

    val MT_FILES = listOf(
        mtFile("encoder_model_quantized.onnx", MT_ENCODER, MT_ENCODER_BYTES),
        mtFile("decoder_model_quantized.onnx", MT_DECODER, MT_DECODER_BYTES),
        mtFile("decoder_with_past_model_quantized.onnx", MT_DECODER_WITH_PAST, MT_DECODER_WITH_PAST_BYTES),
        mtFile("tokenizer_source.json", MT_TOKENIZER_SOURCE, MT_TOKENIZER_SOURCE_BYTES),
        mtFile("tokenizer_target.json", MT_TOKENIZER_TARGET, MT_TOKENIZER_TARGET_BYTES)
    )

    /** Total bytes the app downloads (smaller than the installed size because files are compressed). */
    val DOWNLOAD_BYTES: Long =
        TINYASR_GZ_BYTES + TTS_TAR_BYTES + VAD_BYTES + MT_FILES.sumOf { it.bytes }

    fun file(root: File, relPath: String): File = File(root, relPath)

    /** Checks a folder that already holds the final TinyASR files (also used for the temp folder). */
    fun tinyAsrDirReady(dir: File): Boolean =
        TINYASR_FILES.all { hasExactSize(File(dir, it.fileName), it.bytes) }

    fun tinyAsrReady(root: File): Boolean = tinyAsrDirReady(File(root, TINYASR_DIR))

    fun vadReady(root: File): Boolean = hasExactSize(file(root, VAD_PATH), VAD_BYTES)

    /** Checks a folder that already holds the final Persian voice files (used for the temp folder). */
    fun ttsDirReady(dir: File): Boolean =
        hasExactSize(File(dir, TTS_MODEL_FILE), TTS_MODEL_BYTES) &&
            File(dir, "tokens.txt").length() > 500 &&
            File(File(dir, "espeak-ng-data"), "fa_dict").exists()

    fun ttsReady(root: File): Boolean = ttsDirReady(File(root, TTS_DIR))

    fun mtReady(root: File): Boolean = MT_FILES.all { hasExactSize(file(root, it.relPath), it.bytes) }

    fun isReady(root: File): Boolean =
        tinyAsrReady(root) && vadReady(root) && ttsReady(root) && mtReady(root)

    private fun hasExactSize(f: File, bytes: Long): Boolean = f.isFile && f.length() == bytes
}
