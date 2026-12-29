package com.formom.app.asr

import com.formom.app.audio.StreamingResampler
import com.formom.app.models.ModelCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File

/** One word from tinyasr, with times in seconds from the start of the audio. */
data class TinyAsrWord(val text: String, val start: Float, val end: Float, val join: Boolean)

/** One event from a live tinyasr session. */
data class TinyAsrEvent(
    val type: String,
    val words: List<TinyAsrWord> = emptyList(),
    val tail: List<TinyAsrWord> = emptyList(),
    val eouP: Float = 0f
)

/** Joins words the way tinyasr writes them: "join" words attach to the previous word without a space. */
fun joinTinyAsrWords(words: List<TinyAsrWord>): String {
    val sb = StringBuilder()
    for (w in words) {
        val text = w.text
        if (text.isEmpty()) continue
        if (sb.isNotEmpty() && !w.join) {
            val last = sb[sb.length - 1]
            if (last != ' ' && last != '\n') sb.append(' ')
        }
        sb.append(text)
    }
    return sb.toString().trim()
}

private fun parseWords(array: JSONArray?): List<TinyAsrWord> {
    if (array == null) return emptyList()
    val out = ArrayList<TinyAsrWord>(array.length())
    for (i in 0 until array.length()) {
        val o = array.optJSONObject(i) ?: continue
        val text = o.optString("text", "")
        if (text.isEmpty()) continue
        out.add(
            TinyAsrWord(
                text = text,
                start = o.optDouble("start", 0.0).toFloat(),
                end = o.optDouble("end", 0.0).toFloat(),
                join = o.optBoolean("join", false)
            )
        )
    }
    return out
}

internal fun parseTinyAsrEvents(json: String?): List<TinyAsrEvent> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(json)
        val out = ArrayList<TinyAsrEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o: JSONObject = arr.optJSONObject(i) ?: continue
            when (val type = o.optString("type", "")) {
                "commit", "replace" -> out.add(TinyAsrEvent(type, words = parseWords(o.optJSONArray("words"))))
                "partial" -> out.add(
                    TinyAsrEvent(
                        "partial",
                        words = parseWords(o.optJSONArray("open")),
                        tail = parseWords(o.optJSONArray("tail"))
                    )
                )
                "eou" -> out.add(TinyAsrEvent("eou", eouP = o.optDouble("p", 0.0).toFloat()))
                else -> {}
            }
        }
        out
    } catch (e: Exception) {
        emptyList()
    }
}

/** Live streaming recognition session: push 16 kHz mono audio in chunks, read events. */
class TinyAsrSession internal constructor(private var handle: Long) : Closeable {
    val isOpen: Boolean get() = handle != 0L

    fun push(samples: FloatArray, offset: Int = 0, len: Int = samples.size - offset): List<TinyAsrEvent> {
        val h = handle
        if (h == 0L || len <= 0) return emptyList()
        return parseTinyAsrEvents(TinyAsrNative.nativeSessionPush(h, samples, offset, len))
    }

    fun finish(): List<TinyAsrEvent> {
        val h = handle
        if (h == 0L) return emptyList()
        return parseTinyAsrEvents(TinyAsrNative.nativeSessionFinish(h))
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) TinyAsrNative.nativeSessionFree(h)
    }
}

/** Full-context transcription of a recorded clip (constant audio RAM, sentence pieces). */
class TinyAsrFile internal constructor(private var handle: Long) : Closeable {
    val isOpen: Boolean get() = handle != 0L

    fun push(samples: FloatArray, offset: Int = 0, len: Int = samples.size - offset) {
        val h = handle
        if (h != 0L && len > 0) TinyAsrNative.nativeFilePush(h, samples, offset, len)
    }

    fun finish() {
        val h = handle
        if (h != 0L) TinyAsrNative.nativeFileFinish(h)
    }

    /** Next finished piece of words, or null when all pieces have been read. */
    fun next(): List<TinyAsrWord>? {
        val h = handle
        if (h == 0L) return null
        val json = TinyAsrNative.nativeFileNext(h) ?: return null
        return parseWords(JSONArray(json))
    }

    fun positionSeconds(): Float {
        val h = handle
        return if (h == 0L) -1f else TinyAsrNative.nativeFilePosition(h)
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) TinyAsrNative.nativeFileFree(h)
    }
}

/** Spoken language identification (tinylid). Hears only the speech that Silero VAD finds. */
class TinyAsrLid private constructor(private var handle: Long) : Closeable {
    data class Detection(val lang: String, val probability: Float)

    fun detect(samples: FloatArray, candidates: String): Detection? {
        val h = handle
        if (h == 0L || samples.isEmpty()) return null
        val raw = TinyAsrNative.nativeLidDetect(h, samples, samples.size, candidates) ?: return null
        val tab = raw.indexOf('\t')
        if (tab <= 0) return Detection(raw, 1f)
        return Detection(raw.substring(0, tab), raw.substring(tab + 1).toFloatOrNull() ?: 0f)
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) TinyAsrNative.nativeLidFree(h)
    }

    companion object {
        fun load(lidFile: File, vadFile: File, threads: Int): TinyAsrLid {
            val h = TinyAsrNative.nativeLidLoad(lidFile.absolutePath, vadFile.absolutePath, threads)
            if (h == 0L) {
                throw IllegalStateException("Could not load the TinyASR language detector: ${TinyAsrNative.nativeLastError()}")
            }
            return TinyAsrLid(h)
        }
    }
}

/** Loaded TinyASR recognizer models (one .tzf model can hold several languages). */
class TinyAsrModels private constructor(internal var handle: Long, val languages: List<String>) : Closeable {
    fun newSession(lang: String, beam: Int = 0, lowCpu: Boolean = false): TinyAsrSession? {
        val h = handle
        if (h == 0L) return null
        val s = TinyAsrNative.nativeSessionNew(h, lang, beam, lowCpu)
        return if (s == 0L) null else TinyAsrSession(s)
    }

    fun newFile(lang: String, beam: Int = 0): TinyAsrFile? {
        val h = handle
        if (h == 0L) return null
        val f = TinyAsrNative.nativeFileNew(h, lang, beam)
        return if (f == 0L) null else TinyAsrFile(f)
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) TinyAsrNative.nativeModelsFree(h)
    }

    companion object {
        fun load(asrFile: File, vadFile: File, paraFile: File?, threads: Int): TinyAsrModels {
            val h = TinyAsrNative.nativeLoad(
                asrFile.absolutePath,
                vadFile.absolutePath,
                paraFile?.absolutePath,
                threads
            )
            if (h == 0L) {
                throw IllegalStateException("Could not load the TinyASR model: ${TinyAsrNative.nativeLastError()}")
            }
            val count = TinyAsrNative.nativeLangCount(h)
            val langs = ArrayList<String>(count)
            for (i in 0 until count) langs.add(TinyAsrNative.nativeLang(h, i))
            return TinyAsrModels(h, langs)
        }
    }
}

/**
 * The only speech-recognition engine of For Mom.
 *
 * Models: TinyASR "en-fa" (English + Persian, INT4) with tinyasr's Silero VAD and
 * tinylid spoken-language identification. All work runs on the phone CPU, offline.
 */
class TinyAsr private constructor(
    private val models: TinyAsrModels,
    private val lid: TinyAsrLid,
    /** Languages this build recognizes, from the loaded model (normally "en" and "fa"). */
    val languages: List<String>,
    /** Comma-separated candidate list for tinylid, for example "en,fa". */
    val candidates: String
) : Closeable {

    data class Result(val text: String, val lang: String)

    /** Live recognition session for one language (streaming + end-of-turn). */
    fun newStream(lang: String, beam: Int = 0, lowCpu: Boolean = false): TinyAsrSession? =
        models.newSession(lang, beam, lowCpu)

    fun detectLanguage(samples: FloatArray): TinyAsrLid.Detection? {
        if (samples.isEmpty()) return null
        return lid.detect(samples, candidates)
    }

    /**
     * Transcribes one recorded utterance. The spoken language is chosen by tinylid
     * among the model's languages. Returns empty text when there is no speech or
     * the language is not supported by the loaded model.
     */
    fun transcribe(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): Result {
        if (samples.isEmpty()) return Result("", "")
        val pcm = if (sampleRate == SAMPLE_RATE) samples else {
            StreamingResampler(sampleRate, SAMPLE_RATE).process(samples)
        }
        val det = lid.detect(pcm, candidates) ?: return Result("", "")
        if (det.probability < MIN_LANGUAGE_CONFIDENCE) return Result("", det.lang)
        return transcribeAs(pcm, det.lang)
    }

    /** Transcribes 16 kHz mono audio in a language already chosen by tinylid. */
    fun transcribeAs(samples: FloatArray, lang: String, beam: Int = 0): Result {
        if (samples.isEmpty()) return Result("", lang)
        val file = models.newFile(lang, beam) ?: return Result("", lang)
        file.use { f ->
            f.push(samples, 0, samples.size)
            f.finish()
            val words = ArrayList<TinyAsrWord>()
            while (true) {
                val piece = f.next() ?: break
                words.addAll(piece)
            }
            return Result(joinTinyAsrWords(words), lang)
        }
    }

    override fun close() {
        runCatching { models.close() }
        runCatching { lid.close() }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val MIN_LANGUAGE_CONFIDENCE = 0.30f
        private val PREFERRED = listOf("en", "fa")

        fun fromDir(modelsDir: File, threads: Int): TinyAsr {
            val vad = File(modelsDir, ModelCatalog.TINYASR_VAD)
            val para = File(modelsDir, ModelCatalog.TINYASR_PARA).takeIf { it.isFile }
            val models = TinyAsrModels.load(File(modelsDir, ModelCatalog.TINYASR_MODEL), vad, para, threads)
            val langs = models.languages
            val candidates = PREFERRED.filter { want -> langs.any { it.equals(want, ignoreCase = true) } }
                .ifEmpty { langs }
                .joinToString(",")
            if (candidates.isEmpty()) {
                models.close()
                throw IllegalStateException("The TinyASR model has no languages.")
            }
            val lid = try {
                TinyAsrLid.load(File(modelsDir, ModelCatalog.TINYASR_LID), vad, threads)
            } catch (e: Exception) {
                models.close()
                throw e
            }
            return TinyAsr(models, lid, langs, candidates)
        }
    }
}
