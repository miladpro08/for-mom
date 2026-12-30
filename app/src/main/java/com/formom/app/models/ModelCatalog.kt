package com.formom.app.models

import java.io.File
import java.security.MessageDigest

/**
 * Everything known about the AI models that are built into the APK.
 *
 * The files live in `app/src/main/assets/models/...` (staged and SHA-256 checked by the build
 * workflow) and are unpacked into the app's private storage on first launch. Every bundled file
 * is pinned by name, size and SHA-256. The TinyASR files are the exact upstream files (taken
 * from the upstream .gz archives at the pinned commit and decompressed at build time). After a
 * file has been verified once, the catalog checks its exact size on later launches.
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
    const val TINYASR_VAD_BYTES = 2_204_103L
    const val TINYASR_LID_BYTES = 4_443_098L
    const val TINYASR_PARA_BYTES = 809_036L
    // SHA-256 of the bundled TinyASR files (exact decompressed upstream files, pinned commit).
    const val TINYASR_MODEL_SHA256 = "35464d05b0f542c898a1194fb7d5abcb99f2743760abcf4dc48934e08a0583c8"
    const val TINYASR_VAD_SHA256 = "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"
    const val TINYASR_LID_SHA256 = "fd4535843d26625a3267b5ca269e145007c62188da718672930bb409653e64bc"
    const val TINYASR_PARA_SHA256 = "0a1d94dd4580a67ba3a38946ff66681e2640bf02e411604410a12b6103896ac9"

    // Obsolete Whisper storage from For Mom 1.0.x; removed during model setup.
    const val LEGACY_WHISPER_DIR = "whisper"

    // Root folder of the bundled model assets inside the APK.
    const val ASSET_DIR = "models"

    // Silero VAD for the segmenter used by file dubbing (sherpa-onnx, v4).
    const val VAD_PATH = "vad/silero_vad.onnx"
    const val VAD_BYTES = 643_854L
    const val VAD_SHA256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"

    // Khadijah female Persian-English Matcha TTS with HiFi-GAN vocoder and eSpeak-ng data.
    const val TTS_DIR = "tts/matcha-tts-fa_en-khadijah"
    const val TTS_MODEL_FILE = "model.onnx"
    const val TTS_MODEL = "$TTS_DIR/$TTS_MODEL_FILE"
    const val TTS_TOKENS = "$TTS_DIR/tokens.txt"
    const val TTS_VOCODER_FILE = "hifigan_v2.onnx"
    const val TTS_VOCODER = "$TTS_DIR/$TTS_VOCODER_FILE"
    const val TTS_ESPEAK_DIR = "$TTS_DIR/espeak-ng-data"
    const val TTS_TAR_BYTES = 80064875L
    const val TTS_ARCHIVE_SHA256 = "2a11571f0f4f3211567a1487b4c0cccf9bfb820528671797549c9ae8e758cd4d"
    const val TTS_MODEL_BYTES = 74274830L
    const val TTS_MODEL_SHA256 = "f787627c08c782fc47b7d3a8131cfa25e58eb3a9de117a39723f36cab9c682bc"
    const val TTS_VOCODER_BYTES = 3749714L
    const val TTS_VOCODER_SHA256 = "a41d404cce7924493540238da5b30a4bc14b6ddaf1a37f3c79fa4f59548c19f0"
    const val TTS_TOKENS_BYTES = 940L
    const val TTS_TOKENS_SHA256 = "a150821b57f584b5b76219e3d26441d85b857a4ea55675eafa9168c79bdfa54c"
    const val TTS_ARCHIVE_PREFIX = "matcha-tts-fa_en-khadijah/"
    // Total unpacked Matcha model, vocoder, tokens and eSpeak-ng assets (set by CI staging).
    const val TTS_EXTRACTED_BYTES = 96017135L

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
    const val MT_ENCODER_SHA256 = "62bc743a3db5b6d0e08e8ae3ad656ad6fa27b3937edec93fd0f723d1dd2681be"
    const val MT_DECODER_SHA256 = "ad147b8729fcd3bcc144d4c2bea7f73bb71ac406eedc593a978aa40fa9e05fd8"
    const val MT_DECODER_WITH_PAST_SHA256 = "c6737d83d924b6e808d0129976666e891a4ae6ccbd8473c59a592de404054363"
    const val MT_TOKENIZER_SOURCE_SHA256 = "962190a69b7436df45b2a3eed0d78eec868a6e0e3e827ff3f4c93fc428730357"
    const val MT_TOKENIZER_TARGET_SHA256 = "962190a69b7436df45b2a3eed0d78eec868a6e0e3e827ff3f4c93fc428730357"

    const val TINYASR_ASSET_DIR = "$ASSET_DIR/tinyasr"
    const val VAD_ASSET = "$ASSET_DIR/vad/silero_vad.onnx"
    const val TTS_ASSET = "$ASSET_DIR/tts/matcha-fa_en-khadijah.tar.bz2"
    const val MT_ASSET_DIR = "$ASSET_DIR/mt"

    /** One plain file stored in the APK assets and copied to [relPath] under the model root. */
    data class BundledFile(
        val assetPath: String,
        val relPath: String,
        val bytes: Long,
        val sha256: String
    )

    private fun tinyAsrFile(
        fileName: String,
        bytes: Long,
        sha256: String
    ) = BundledFile(
        assetPath = "$TINYASR_ASSET_DIR/$fileName",
        relPath = "$TINYASR_DIR/$fileName",
        bytes = bytes,
        sha256 = sha256
    )

    val TINYASR_FILES = listOf(
        tinyAsrFile(TINYASR_MODEL_FILE, TINYASR_MODEL_BYTES, TINYASR_MODEL_SHA256),
        tinyAsrFile(TINYASR_VAD_FILE, TINYASR_VAD_BYTES, TINYASR_VAD_SHA256),
        tinyAsrFile(TINYASR_LID_FILE, TINYASR_LID_BYTES, TINYASR_LID_SHA256),
        tinyAsrFile(TINYASR_PARA_FILE, TINYASR_PARA_BYTES, TINYASR_PARA_SHA256)
    )

    /** The Persian voice is bundled as its original .tar.bz2 archive; [relPath] is its target folder. */
    val TTS_ARCHIVE = BundledFile(TTS_ASSET, TTS_DIR, TTS_TAR_BYTES, TTS_ARCHIVE_SHA256)

    val VAD_FILE = BundledFile(VAD_ASSET, VAD_PATH, VAD_BYTES, VAD_SHA256)

    private fun mtFile(name: String, relPath: String, bytes: Long, sha256: String) =
        BundledFile("$MT_ASSET_DIR/$name", relPath, bytes, sha256)

    val MT_FILES = listOf(
        mtFile("encoder_model_quantized.onnx", MT_ENCODER, MT_ENCODER_BYTES, MT_ENCODER_SHA256),
        mtFile("decoder_model_quantized.onnx", MT_DECODER, MT_DECODER_BYTES, MT_DECODER_SHA256),
        mtFile("decoder_with_past_model_quantized.onnx", MT_DECODER_WITH_PAST, MT_DECODER_WITH_PAST_BYTES, MT_DECODER_WITH_PAST_SHA256),
        mtFile("tokenizer_source.json", MT_TOKENIZER_SOURCE, MT_TOKENIZER_SOURCE_BYTES, MT_TOKENIZER_SOURCE_SHA256),
        mtFile("tokenizer_target.json", MT_TOKENIZER_TARGET, MT_TOKENIZER_TARGET_BYTES, MT_TOKENIZER_TARGET_SHA256)
    )

    /** Total size of the model files stored in the APK assets (before APK compression). */
    val BUNDLED_ASSET_BYTES: Long =
        TINYASR_FILES.sumOf { it.bytes } + VAD_BYTES + TTS_TAR_BYTES + MT_FILES.sumOf { it.bytes }

    /** Total size of the model files after unpacking into the app's private storage. */
    val EXTRACTED_BYTES: Long =
        TINYASR_FILES.sumOf { it.bytes } + VAD_BYTES + TTS_EXTRACTED_BYTES + MT_FILES.sumOf { it.bytes }

    /** All asset paths that must be present in the APK. */
    fun bundledAssetPaths(): List<String> =
        TINYASR_FILES.map { it.assetPath } + VAD_FILE.assetPath + TTS_ARCHIVE.assetPath + MT_FILES.map { it.assetPath }

    /**
     * Stable fingerprint of everything that is unpacked: asset names, sizes and checksums.
     * Stored in the readiness marker so a new app build with different bundled models
     * unpacks again, while unchanged models are reused.
     */
    fun bundledFingerprint(): String {
        val sb = StringBuilder()
        sb.append("format=1\n")
        for (f in TINYASR_FILES) {
            sb.append("tinyasr|").append(f.assetPath).append('|').append(f.relPath).append('|')
                .append(f.bytes).append('|').append(f.sha256).append('\n')
        }
        sb.append("vad|").append(VAD_FILE.assetPath).append('|').append(VAD_FILE.relPath).append('|')
            .append(VAD_FILE.bytes).append('|').append(VAD_FILE.sha256).append('\n')
        sb.append("tts|").append(TTS_ARCHIVE.assetPath).append('|').append(TTS_ARCHIVE.relPath).append('|')
            .append(TTS_ARCHIVE.bytes).append('|').append(TTS_ARCHIVE.sha256).append('|')
             .append(TTS_MODEL_BYTES).append('|').append(TTS_MODEL_SHA256).append('|')
            .append(TTS_VOCODER_BYTES).append('|').append(TTS_VOCODER_SHA256).append('|')
            .append(TTS_TOKENS_BYTES).append('|').append(TTS_TOKENS_SHA256).append('|').append(TTS_EXTRACTED_BYTES).append('\n')
        for (f in MT_FILES) {
            sb.append("mt|").append(f.assetPath).append('|').append(f.relPath).append('|')
                .append(f.bytes).append('|').append(f.sha256).append('\n')
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(sb.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun file(root: File, relPath: String): File = File(root, relPath)

    /** Checks a folder that already holds the final TinyASR files (also used for the staging folder). */
    fun tinyAsrDirReady(dir: File): Boolean =
        TINYASR_FILES.all { hasExactSize(File(dir, it.assetPath.substringAfterLast('/')), it.bytes) }

    fun tinyAsrReady(root: File): Boolean = tinyAsrDirReady(File(root, TINYASR_DIR))

    fun vadReady(root: File): Boolean = hasExactSize(file(root, VAD_PATH), VAD_BYTES)

    /** Checks a folder that already holds the final Persian voice files (used for the staging folder). */
    fun ttsDirReady(dir: File): Boolean =
        hasExactSize(File(dir, TTS_MODEL_FILE), TTS_MODEL_BYTES) &&
            hasExactSize(File(dir, TTS_VOCODER_FILE), TTS_VOCODER_BYTES) &&
            hasExactSize(File(dir, "tokens.txt"), TTS_TOKENS_BYTES) &&
            File(File(dir, "espeak-ng-data"), "fa_dict").isFile

    fun ttsReady(root: File): Boolean = ttsDirReady(File(root, TTS_DIR))

    fun mtReady(root: File): Boolean = MT_FILES.all { hasExactSize(file(root, it.relPath), it.bytes) }

    fun isReady(root: File): Boolean =
        tinyAsrReady(root) && vadReady(root) && ttsReady(root) && mtReady(root)

    private fun hasExactSize(f: File, bytes: Long): Boolean = f.isFile && f.length() == bytes
}
