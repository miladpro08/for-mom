package com.formom.app

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.formom.app.audio.AudioPlayer
import com.formom.app.models.ModelCatalog
import com.formom.app.models.ModelManager
import com.formom.app.mt.MarianTranslator
import com.formom.app.tts.PersianTts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Caption-first YouTube translator. It reads publicly available caption tracks only;
 * it does not download video/audio or bypass private, DRM, or access restrictions.
 */
class YoutubeTranscriptActivity : AppCompatActivity() {
    private data class Cue(val startMs: Long, val endMs: Long, val text: String)
    private lateinit var urlInput: EditText
    private lateinit var status: TextView
    private lateinit var output: EditText
    private lateinit var progress: ProgressBar
    private lateinit var fetchButton: Button
    private lateinit var translateButton: Button
    private lateinit var speakButton: Button
    private lateinit var exportButton: Button
    private var sourceCues: List<Cue> = emptyList()
    private var translatedCues: List<Cue> = emptyList()
    private var player: AudioPlayer? = null
    private var tts: PersianTts? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "YouTube transcript → فارسی"
        setContentView(buildUi())
        if (!ModelCatalog.isReady(ModelManager.modelsDir(this))) {
            status.text = "Download the AI models on the main screen first."
            fetchButton.isEnabled = false
            translateButton.isEnabled = false
            speakButton.isEnabled = false
        }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 24)
            setBackgroundColor(0xFF101722.toInt())
        }
        fun label(text: String, size: Float = 15f) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(0xFFEAF0F8.toInt())
            setPadding(0, 8, 0, 8)
        }
        urlInput = EditText(this).apply {
            hint = "Paste a YouTube video URL"
            setSingleLine(true)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9AA8B8.toInt())
            setPadding(12, 12, 12, 12)
        }
        status = label("Uses available captions; no video downloading.")
        progress = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        output = EditText(this).apply {
            hint = "Transcript and Persian translation will appear here. You can edit the Persian text."
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9AA8B8.toInt())
            minLines = 10
            gravity = android.view.Gravity.TOP
            setPadding(12, 12, 12, 12)
        }
        fetchButton = Button(this).apply {
            text = "1 · Get available transcript"
            setOnClickListener { fetchTranscript() }
        }
        translateButton = Button(this).apply {
            text = "2 · Translate transcript to Persian"
            isEnabled = false
            setOnClickListener { translateTranscript() }
        }
        speakButton = Button(this).apply {
            text = "3 · Speak Persian translation"
            isEnabled = false
            setOnClickListener { speakTranslation() }
        }
        exportButton = Button(this).apply {
            text = "Export Persian subtitles (SRT)"
            isEnabled = false
            setOnClickListener { shareSrt() }
        }
        root.addView(label("YouTube transcript translator", 23f))
        root.addView(label("Paste a public video link. English captions are preferred; other available captions can be displayed but this model translates English → Persian."))
        root.addView(urlInput, LinearLayout.LayoutParams(-1, -2))
        root.addView(fetchButton)
        root.addView(translateButton)
        root.addView(progress)
        root.addView(status)
        root.addView(label("Transcript / Persian translation (editable)", 14f))
        root.addView(output, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(speakButton)
        root.addView(exportButton)
        return ScrollView(this).apply { addView(root) }
    }

    private fun setBusy(busy: Boolean, message: String) {
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        status.text = message
        fetchButton.isEnabled = !busy
        translateButton.isEnabled = !busy && sourceCues.isNotEmpty()
        speakButton.isEnabled = !busy && output.text.isNotBlank() && translatedCues.isNotEmpty()
        exportButton.isEnabled = !busy && translatedCues.isNotEmpty()
    }

    private fun fetchTranscript() {
        val id = videoId(urlInput.text.toString())
        if (id == null) {
            status.text = "That does not look like a supported YouTube video URL."
            return
        }
        setBusy(true, "Looking for available captions…")
        lifecycleScope.launch {
            try {
                val cues = withContext(Dispatchers.IO) { loadCaptions(id) }
                sourceCues = cues
                translatedCues = emptyList()
                output.setText(cues.joinToString("\n") { it.text })
                translateButton.isEnabled = cues.isNotEmpty()
                speakButton.isEnabled = false
                exportButton.isEnabled = false
                setBusy(false, "Loaded ${cues.size} caption cues. Review the transcript, then translate.")
            } catch (e: Exception) {
                sourceCues = emptyList()
                setBusy(false, e.message ?: "Could not retrieve captions.")
            }
        }
    }

    private fun translateTranscript() {
        if (sourceCues.isEmpty()) return
        setBusy(true, "Loading Marian English → Persian model…")
        lifecycleScope.launch {
            var translator: MarianTranslator? = null
            try {
                val result = withContext(Dispatchers.IO) {
                    translator = MarianTranslator.load(ModelManager.modelsDir(applicationContext), 2)
                    val groups = groupCues(sourceCues)
                    groups.map { cue ->
                        val fa = translator!!.translate(cue.text).trim()
                        if (fa.isBlank()) throw IllegalStateException("The translation model returned empty text.")
                        Cue(cue.startMs, cue.endMs, fa)
                    }
                }
                translatedCues = result
                output.setText(result.joinToString("\n\n") { it.text })
                setBusy(false, "Translated ${result.size} caption sections. You can edit the Persian text before speaking or exporting.")
                speakButton.isEnabled = true
                exportButton.isEnabled = true
            } catch (e: Exception) {
                setBusy(false, "Translation failed: ${e.message ?: "unknown error"}")
            } finally {
                withContext(Dispatchers.IO) { runCatching { translator?.close() } }
            }
        }
    }

    private fun speakTranslation() {
        val text = output.text.toString().trim()
        if (text.isBlank()) return
        setBusy(true, "Generating Persian speech…")
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val voice = PersianTts.load(ModelManager.modelsDir(applicationContext), 2)
                    val samples = voice.synthesize(text)
                    if (samples.isEmpty()) throw IllegalStateException("No Persian speech was generated.")
                    val audio = AudioPlayer()
                    audio.start(voice.sampleRate)
                    audio.enqueue(samples, dropOld = false)
                    player?.stop()
                    tts?.close()
                    player = audio
                    tts = voice
                }
                setBusy(false, "Persian speech is playing.")
                speakButton.isEnabled = true
            } catch (e: Exception) {
                setBusy(false, "Speech generation failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    private fun shareSrt() {
        val cues = translatedCues
        if (cues.isEmpty()) return
        val srt = cues.mapIndexed { i, cue ->
            "${i + 1}\n${srtTime(cue.startMs)} --> ${srtTime(cue.endMs)}\n${cue.text}\n"
        }.joinToString("\n")
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/x-subrip"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Persian subtitles")
            putExtra(android.content.Intent.EXTRA_TEXT, srt)
        }
        startActivity(android.content.Intent.createChooser(send, "Share Persian SRT"))
    }

    override fun onDestroy() {
        player?.stop()
        tts?.close()
        super.onDestroy()
    }

    private fun videoId(raw: String): String? {
        val value = raw.trim()
        val patterns = listOf(
            Regex("(?:youtube\\.com/watch\\?(?:[^#]*&)?v=|youtu\\.be/|youtube\\.com/shorts/|youtube\\.com/embed/)([A-Za-z0-9_-]{11})"),
            Regex("^([A-Za-z0-9_-]{11})$")
        )
        return patterns.firstNotNullOfOrNull { it.find(value)?.groupValues?.get(1) }
    }

    private fun loadCaptions(id: String): List<Cue> {
        val watch = httpGet("https://www.youtube.com/watch?v=$id")
        val marker = "ytInitialPlayerResponse"
        val markerAt = watch.indexOf(marker)
        if (markerAt < 0) throw IllegalStateException("YouTube did not expose caption metadata for this video.")
        val start = watch.indexOf('{', markerAt + marker.length)
        if (start < 0) throw IllegalStateException("Could not read YouTube player metadata.")
        val jsonText = extractJsonObject(watch, start)
        val root = JSONObject(jsonText)
        val renderer = root.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?: throw IllegalStateException("This video has no captions available to this app.")
        val tracks = renderer.optJSONArray("captionTracks")
            ?: throw IllegalStateException("This video has no caption tracks.")
        if (tracks.length() == 0) throw IllegalStateException("This video has no available captions.")
        var chosen: JSONObject? = null
        for (i in 0 until tracks.length()) {
            val track = tracks.optJSONObject(i) ?: continue
            if (track.optString("languageCode").startsWith("en")) { chosen = track; break }
            if (chosen == null) chosen = track
        }
        val base = chosen?.optString("baseUrl").orEmpty()
        if (base.isBlank()) throw IllegalStateException("YouTube did not provide a usable caption URL.")
        val separator = if (base.contains("?")) "&" else "?"
        val captionJson = httpGet(base + separator + "fmt=json3")
        val events = JSONObject(captionJson).optJSONArray("events")
            ?: throw IllegalStateException("Caption response was empty or unsupported.")
        val cues = ArrayList<Cue>()
        for (i in 0 until events.length()) {
            val event = events.optJSONObject(i) ?: continue
            val segs = event.optJSONArray("segs") ?: continue
            val text = buildString {
                for (j in 0 until segs.length()) append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
            }.replace("\\n", " ").replace(Regex("\\s+"), " ").trim()
            if (text.isBlank()) continue
            val begin = event.optLong("tStartMs", 0L)
            val end = begin + event.optLong("dDurationMs", 1800L).coerceAtLeast(500L)
            cues.add(Cue(begin, end, text))
        }
        if (cues.isEmpty()) throw IllegalStateException("No readable caption text was returned.")
        return cues
    }

    private fun httpGet(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("YouTube request failed (HTTP $code).")
            body
        } finally {
            connection.disconnect()
        }
    }

    private fun extractJsonObject(source: String, from: Int): String {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in from until source.length) {
            val ch = source[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\\\') escaped = true
                else if (ch == '"') inString = false
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return source.substring(from, i + 1)
                    }
                }
            }
        }
        throw IllegalStateException("YouTube player metadata was incomplete.")
    }

    /** Join fragmented auto-caption lines into sentence-sized translation units. */
    private fun groupCues(cues: List<Cue>): List<Cue> {
        val out = ArrayList<Cue>()
        var start = cues.first().startMs
        var end = start
        val text = StringBuilder()
        for (cue in cues) {
            val next = if (text.isEmpty()) cue.text else "${text} ${cue.text}"
            if (text.isNotEmpty() && next.length > 360) {
                out.add(Cue(start, end, text.toString().trim()))
                text.setLength(0)
                start = cue.startMs
            }
            if (text.isEmpty()) start = cue.startMs
            if (text.isNotEmpty()) text.append(' ')
            text.append(cue.text)
            end = cue.endMs
            if (cue.text.matches(Regex("(?s).*?[.!?؟۔][\"')\\]]*$"))) {
                out.add(Cue(start, end, text.toString().trim()))
                text.setLength(0)
            }
        }
        if (text.isNotEmpty()) out.add(Cue(start, end, text.toString().trim()))
        return out
    }

    private fun srtTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0)
        val hours = safe / 3600000
        val minutes = (safe % 3600000) / 60000
        val seconds = (safe % 60000) / 1000
        val millis = safe % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }
}
