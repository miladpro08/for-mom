package com.formom.app.models

import java.io.File

/**
 * Everything known about the on-device models: where they come from, where they
 * are stored and how large they must be. Sizes are checked after download so a
 * broken file is reported instead of failing later inside native code.
 */
object ModelCatalog {
    // Whisper tiny multilingual (sherpa-onnx export, int8)
    const val WHISPER_DIR = "whisper"
    const val WHISPER_ENCODER_FILE = "tiny-encoder.int8.onnx"
    const val WHISPER_DECODER_FILE = "tiny-decoder.int8.onnx"
    const val WHISPER_TOKENS_FILE = "tiny-tokens.txt"
    const val WHISPER_ENCODER = "$WHISPER_DIR/$WHISPER_ENCODER_FILE"
    const val WHISPER_DECODER = "$WHISPER_DIR/$WHISPER_DECODER_FILE"
    const val WHISPER_TOKENS = "$WHISPER_DIR/$WHISPER_TOKENS_FILE"
    const val WHISPER_TAR_BYTES = 116_204_861L
    const val WHISPER_ENCODER_BYTES = 12_937_772L
    const val WHISPER_DECODER_BYTES = 89_855_401L
    const val WHISPER_TOKENS_BYTES = 816_730L

    // Silero VAD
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

    // Whisper tiny: direct files from Hugging Face (first choice) with hf-mirror
    // and the GitHub release archive (second choice in ModelManager).
    const val URL_WHISPER_HF =
        "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/main"
    const val URL_WHISPER_HF_MIRROR =
        "https://hf-mirror.com/csukuangfj/sherpa-onnx-whisper-tiny/resolve/main"
    const val URL_WHISPER =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2"
    const val URL_VAD =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
    const val URL_TTS =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-fa_IR-gyro-medium-int8.tar.bz2"
    const val URL_MT_BASE =
        "https://huggingface.co/omid1989ahmadi/marian-en-fa/resolve/main/onnx-int8"
    const val URL_MT_MIRROR_BASE =
        "https://hf-mirror.com/omid1989ahmadi/marian-en-fa/resolve/main/onnx-int8"

    const val TTS_ARCHIVE_PREFIX = "vits-piper-fa_IR-gyro-medium-int8/"

    /** One file to download; [urls] are tried in order (first is the main source). */
    data class DirectFile(val urls: List<String>, val relPath: String, val bytes: Long)

    /** Three Whisper files with paths relative to the whisper folder. */
    val WHISPER_FILES = listOf(
        DirectFile(
            listOf("$URL_WHISPER_HF/$WHISPER_ENCODER_FILE", "$URL_WHISPER_HF_MIRROR/$WHISPER_ENCODER_FILE"),
            WHISPER_ENCODER_FILE,
            WHISPER_ENCODER_BYTES
        ),
        DirectFile(
            listOf("$URL_WHISPER_HF/$WHISPER_DECODER_FILE", "$URL_WHISPER_HF_MIRROR/$WHISPER_DECODER_FILE"),
            WHISPER_DECODER_FILE,
            WHISPER_DECODER_BYTES
        ),
        DirectFile(
            listOf("$URL_WHISPER_HF/$WHISPER_TOKENS_FILE", "$URL_WHISPER_HF_MIRROR/$WHISPER_TOKENS_FILE"),
            WHISPER_TOKENS_FILE,
            WHISPER_TOKENS_BYTES
        )
    )

    private fun mtFile(name: String, relPath: String, bytes: Long) =
        DirectFile(listOf("$URL_MT_BASE/$name", "$URL_MT_MIRROR_BASE/$name"), relPath, bytes)

    val MT_FILES = listOf(
        mtFile("encoder_model_quantized.onnx", MT_ENCODER, MT_ENCODER_BYTES),
        mtFile("decoder_model_quantized.onnx", MT_DECODER, MT_DECODER_BYTES),
        mtFile("decoder_with_past_model_quantized.onnx", MT_DECODER_WITH_PAST, MT_DECODER_WITH_PAST_BYTES),
        mtFile("tokenizer_source.json", MT_TOKENIZER_SOURCE, MT_TOKENIZER_SOURCE_BYTES),
        mtFile("tokenizer_target.json", MT_TOKENIZER_TARGET, MT_TOKENIZER_TARGET_BYTES)
    )

    /** Total bytes the app downloads (smaller than the installed size because archives are compressed). */
    val DOWNLOAD_BYTES: Long =
        WHISPER_TAR_BYTES + TTS_TAR_BYTES + VAD_BYTES + MT_FILES.sumOf { it.bytes }

    fun file(root: File, relPath: String): File = File(root, relPath)

    /** Checks a folder that already holds the final Whisper files (used for the temp folder). */
    fun whisperDirReady(dir: File): Boolean =
        hasExactSize(File(dir, WHISPER_ENCODER_FILE), WHISPER_ENCODER_BYTES) &&
            hasExactSize(File(dir, WHISPER_DECODER_FILE), WHISPER_DECODER_BYTES) &&
            hasExactSize(File(dir, WHISPER_TOKENS_FILE), WHISPER_TOKENS_BYTES)

    fun whisperReady(root: File): Boolean = whisperDirReady(File(root, WHISPER_DIR))

    fun vadReady(root: File): Boolean = hasExactSize(file(root, VAD_PATH), VAD_BYTES)

    /** Checks a folder that already holds the final Persian voice files (used for the temp folder). */
    fun ttsDirReady(dir: File): Boolean =
        hasExactSize(File(dir, TTS_MODEL_FILE), TTS_MODEL_BYTES) &&
            File(dir, "tokens.txt").length() > 500 &&
            File(File(dir, "espeak-ng-data"), "fa_dict").exists()

    fun ttsReady(root: File): Boolean = ttsDirReady(File(root, TTS_DIR))

    fun mtReady(root: File): Boolean = MT_FILES.all { hasExactSize(file(root, it.relPath), it.bytes) }

    fun isReady(root: File): Boolean =
        whisperReady(root) && vadReady(root) && ttsReady(root) && mtReady(root)

    private fun hasExactSize(f: File, bytes: Long): Boolean = f.isFile && f.length() == bytes
}
