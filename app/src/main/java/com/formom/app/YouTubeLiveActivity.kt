package com.formom.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.formom.app.audio.AudioPlayer
import com.formom.app.models.ModelManager
import com.formom.app.mt.AzurePersianTranslator
import com.formom.app.mt.TranslationKeyStore
import com.formom.app.tts.PersianTts
import com.formom.app.tts.AzureSpeechTts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.floor
import kotlin.math.roundToInt
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Caption-first YouTube dubbing. It uses caption tracks exposed for the video,
 * translates caption text online, then schedules Persian TTS against the
 * embedded player's playback clock. It does not download or extract video.
 */
class YouTubeLiveActivity : AppCompatActivity() {

    private data class Caption(val startMs: Long, val endMs: Long, val source: String, val persian: String)

    private lateinit var urlInput: EditText
    private lateinit var loadButton: Button
    private lateinit var stopButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var currentCaption: TextView
    private lateinit var transcriptView: TextView
    private lateinit var webView: WebView

    private var loadJob: Job? = null
    private val captions = CopyOnWriteArrayList<Caption>()
    private var nextCaption = 0
    private var tts: PersianTts? = null
    private var azureTts: AzureSpeechTts? = null
    private var audioPlayer: AudioPlayer? = null
    private val dubExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "youtube-fa-tts") }
    private val playing = AtomicBoolean(false)
    @Volatile private var generation = 0

    private val playerBridge = object {
        @JavascriptInterface
        fun onTime(seconds: Double) {
            if (!playing.get() || !seconds.isFinite()) return
            val gen = generation
            dubExecutor.execute {
                if (!playing.get() || gen != generation) return@execute
                val timeMs = (seconds * 1000.0).toLong()
                while (nextCaption < captions.size && captions[nextCaption].startMs <= timeMs + 120) {
                    val item = captions[nextCaption++]
                    // If playback jumped forward or synthesis fell behind, don't
                    // speak captions whose on-screen interval has already passed.
                    if (item.endMs < timeMs - 350L) continue
                    runOnUiThread {
                        if (gen == generation && !isFinishing) {
                            currentCaption.text = item.persian
                            currentCaption.visibility = android.view.View.VISIBLE
                        }
                    }
                    if (azureTts == null && tts == null) continue
                    runCatching {
                        // Keep at most two pending clips so speech doesn't drift
                        // progressively behind the video when TTS is slower than playback.
                        val cloudSamples = azureTts?.let { voice ->
                            runCatching { voice.synthesize(item.persian) }
                                .onFailure { runOnUiThread { status.text = "Azure voice unavailable; using offline Persian voice." } }
                                .getOrNull()
                        }
                        val samples = cloudSamples?.let { cloud ->
                            resampleSamples(cloud, azureTts?.sampleRate ?: 16_000, tts?.sampleRate ?: 16_000)
                        } ?: tts?.synthesize(item.persian)
                        if (samples != null) audioPlayer?.enqueue(samples, dropOld = true)
                    }.onFailure {
                        runOnUiThread { status.text = "Persian voice error: " + (it.message ?: "unknown") }
                    }
                }
            }
        }

        @JavascriptInterface
        fun onPlay() {
            if ((azureTts == null && tts == null) || captions.isEmpty()) return
            if (playing.compareAndSet(false, true)) {
                val player = AudioPlayer()
                audioPlayer = player
                player.start(tts?.sampleRate ?: azureTts!!.sampleRate)
            }
        }

        @JavascriptInterface
        fun onPause() {
            if (playing.compareAndSet(true, false)) {
                audioPlayer?.stop()
                audioPlayer = null
            }
        }

        @JavascriptInterface
        fun onPlayerError(code: Int) {
            runOnUiThread { status.text = "YouTube player error (" + code + "). Embedded playback may be unavailable." }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_youtube_live)
        urlInput = findViewById(R.id.etYoutubeUrl)
        loadButton = findViewById(R.id.btnLoadYoutube)
        stopButton = findViewById(R.id.btnStopYoutube)
        progress = findViewById(R.id.progressYoutube)
        status = findViewById(R.id.tvYoutubeStatus)
        currentCaption = findViewById(R.id.tvYoutubeCurrent)
        transcriptView = findViewById(R.id.tvYoutubeTranscript)
        webView = findViewById(R.id.youtubeWebView)
        configureWebView()
        loadButton.setOnClickListener { loadAndTranslate() }
        stopButton.setOnClickListener { stopDubbing() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(playerBridge, "ForMomBridge")
    }

    private fun loadAndTranslate() {
        val videoId = extractVideoId(urlInput.text.toString().trim())
        if (videoId == null) {
            status.text = "Enter a valid YouTube video URL."
            return
        }
        stopDubbing()
        loadJob?.cancel()
        captions.clear()
        loadButton.isEnabled = false
        progress.visibility = android.view.View.VISIBLE
        status.text = "Finding available captions…"
        transcriptView.text = ""
        loadJob = lifecycleScope.launch {
            var playerShown = false
            val translatedTranscript = ArrayList<String>()
            try {
                val source = withContext(Dispatchers.IO) {
                    val track = fetchCaptionTrack(videoId)
                    val cues = fetchVtt(track.first)
                    track to cues
                }
                val track = source.first
                val rawCues = source.second
                if (rawCues.isEmpty()) throw IllegalStateException("The selected caption track was empty.")

                // Load the Persian voice before starting playback. Captions are then
                // translated progressively so the user doesn't wait for the whole video.
                val credentials = TranslationKeyStore.load(applicationContext)
                azureTts = credentials?.speechKey?.takeIf { it.isNotBlank() }?.let { key ->
                    AzureSpeechTts(key, credentials.region)
                }
                // Keep Piper loaded as a real fallback if Azure Speech is unavailable.
                tts = withContext(Dispatchers.IO) {
                    PersianTts.load(ModelManager.modelsDir(applicationContext), 2)
                }
                val readyThreshold = minOf(8, rawCues.size)
                withContext(Dispatchers.IO) {
                    var processed = 0
                    rawCues.chunked(20).forEach { batch ->
                        val translated = translateBatchToPersian(batch.map { it.text })
                        batch.forEachIndexed { index, cue ->
                            val fa = translated.getOrNull(index).orEmpty()
                            if (fa.isNotBlank()) {
                                captions.add(Caption(cue.startMs, cue.endMs, cue.text, fa))
                                translatedTranscript.add(fa + "\n" + cue.text)
                            }
                        }
                        processed += batch.size
                        withContext(Dispatchers.Main) {
                            transcriptView.text = translatedTranscript.take(100).joinToString("\n\n") +
                                if (translatedTranscript.size > 100) "\n\nShowing first 100 translated captions." else ""
                            if (!playerShown && captions.size >= readyThreshold) {
                                showYouTubePlayer(videoId)
                                stopButton.visibility = android.view.View.VISIBLE
                                playerShown = true
                                status.text = "First captions are ready. Persian dubbing can start now; translating the remaining captions in the background (" + track.second + ")."
                            } else if (playerShown) {
                                status.text = "Translating remaining captions… " + processed + "/" + rawCues.size
                            } else {
                                status.text = "Preparing Persian captions… " + processed + "/" + rawCues.size
                            }
                        }
                    }
                }
                if (captions.isEmpty()) throw IllegalStateException("No translatable caption lines were returned.")
                if (!playerShown) {
                    showYouTubePlayer(videoId)
                    stopButton.visibility = android.view.View.VISIBLE
                    playerShown = true
                }
                transcriptView.text = translatedTranscript.take(100).joinToString("\n\n") +
                    if (translatedTranscript.size > 100) "\n\nShowing first 100 translated captions." else ""
                status.text = captions.size.toString() +
                    " captions translated. Persian voice follows the video timestamps."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (playerShown) stopDubbing()
                status.text = "Could not finish caption translation: " + (e.message ?: "unknown error") +
                    ". If captions are unavailable, return to the main screen and use live audio dubbing."
            } finally {
                progress.visibility = android.view.View.GONE
                loadButton.isEnabled = true
            }
        }
    }

    private fun showYouTubePlayer(videoId: String) {
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>html,body,#player{margin:0;width:100%;height:100%;background:#000}</style></head>
            <body><div id="player"></div>
            <script>
              var tag=document.createElement('script');tag.src='https://www.youtube.com/iframe_api';
              document.head.appendChild(tag);var player;
              function onYouTubeIframeAPIReady(){
                player=new YT.Player('player',{width:'100%',height:'100%',videoId:'$videoId',
                  playerVars:{playsinline:1,rel:0},
                  events:{onReady:function(){setInterval(function(){
                    try{if(player){var s=player.getPlayerState();if(s===1)ForMomBridge.onTime(player.getCurrentTime());}},180);
                  },onStateChange:function(e){if(e.data===1)ForMomBridge.onPlay();else if(e.data===2||e.data===0)ForMomBridge.onPause();},
                  onError:function(e){ForMomBridge.onPlayerError(e.data);}}});
              }
            </script></body></html>
        """.trimIndent()
        webView.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null)
    }

    private fun stopDubbing() {
        playing.set(false)
        generation++
        audioPlayer?.stop()
        audioPlayer = null
        // Serialize native TTS destruction behind any in-flight synthesis call.
        // Closing sherpa-onnx while generate() is running can crash the process.
        val oldVoice = tts
        val oldPlayer = audioPlayer
        tts = null
        azureTts = null
        audioPlayer = null
        runCatching {
            dubExecutor.execute {
                runCatching { oldPlayer?.stop() }
                runCatching { oldVoice?.close() }
            }
        }
        nextCaption = 0
        currentCaption.visibility = android.view.View.GONE
        stopButton.visibility = android.view.View.GONE
    }

    override fun onDestroy() {
        stopDubbing()
        loadJob?.cancel()
        // Let the queued native-resource cleanup finish after any active synthesis.
        dubExecutor.shutdown()
        webView.removeJavascriptInterface("ForMomBridge")
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private data class RawCue(val startMs: Long, val endMs: Long, val text: String)

    private fun fetchCaptionTrack(videoId: String): Pair<String, String> {
        val html = httpGet("https://www.youtube.com/watch?v=" + videoId)
        val marker = "ytInitialPlayerResponse"
        val markerAt = html.indexOf(marker)
        if (markerAt < 0) throw IllegalStateException("YouTube did not expose caption metadata.")
        val objectStart = html.indexOf('{', markerAt + marker.length)
        if (objectStart < 0) throw IllegalStateException("Invalid YouTube player response.")
        val root = JSONObject(extractJsonObject(html, objectStart))
        val tracks = root.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks")
            ?: throw IllegalStateException("No caption tracks are available for this video.")
        if (tracks.length() == 0) throw IllegalStateException("This video has no captions.")
        var chosen: JSONObject? = null
        for (i in 0 until tracks.length()) {
            val item = tracks.optJSONObject(i) ?: continue
            if (chosen == null) chosen = item
            if (item.optString("languageCode").startsWith("en")) { chosen = item; break }
        }
        val selected = chosen ?: throw IllegalStateException("No usable caption track was found.")
        val base = selected.optString("baseUrl")
        if (base.isBlank()) throw IllegalStateException("The caption track URL is missing.")
        val separator = if (base.contains('?')) "&" else "?"
        return (base + separator + "fmt=vtt") to selected.optString("languageCode", "auto")
    }

    private fun fetchVtt(trackUrl: String): List<RawCue> {
        val body = httpGet(trackUrl).replace("\r", "")
        val timing = Regex("""(?m)^(\d{2}:\d{2}:\d{2}\.\d{3}|\d{2}:\d{2}\.\d{3})\s+-->\s+(\d{2}:\d{2}:\d{2}\.\d{3}|\d{2}:\d{2}\.\d{3}).*$""")
        val lines = body.lines()
        val out = ArrayList<RawCue>()
        var i = 0
        while (i < lines.size) {
            val match = timing.find(lines[i].trim())
            if (match == null) { i++; continue }
            val start = parseTimestamp(match.groupValues[1])
            val end = parseTimestamp(match.groupValues[2])
            i++
            val textLines = ArrayList<String>()
            while (i < lines.size && lines[i].isNotBlank() && !timing.containsMatchIn(lines[i])) {
                val line = lines[i].trim()
                if (!line.startsWith("NOTE") && !line.matches(Regex("\\d+"))) textLines.add(line)
                i++
            }
            val clean = textLines.joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").trim()
            if (clean.isNotBlank() && end > start) out.add(RawCue(start, end, clean))
        }
        return out.distinctBy { it.startMs to it.text }.take(2500)
    }

    private fun parseTimestamp(value: String): Long {
        val parts = value.split(':')
        val secondsPart = parts.last().split('.')
        val seconds = secondsPart[0].toLong()
        val millis = secondsPart.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLong() ?: 0L
        val minutes = parts[parts.size - 2].toLong()
        val hours = if (parts.size == 3) parts[0].toLong() else 0L
        return ((hours * 3600 + minutes * 60 + seconds) * 1000) + millis
    }

    private fun resampleSamples(input: FloatArray, inputRate: Int, outputRate: Int): FloatArray {
        if (inputRate == outputRate || input.isEmpty()) return input
        val outputSize = (input.size.toDouble() * outputRate / inputRate).roundToInt().coerceAtLeast(1)
        return FloatArray(outputSize) { index ->
            val position = index.toDouble() * inputRate / outputRate
            val left = floor(position).toInt().coerceIn(0, input.lastIndex)
            val right = (left + 1).coerceAtMost(input.lastIndex)
            val fraction = (position - left).toFloat()
            input[left] + (input[right] - input[left]) * fraction
        }
    }

    private fun translateBatchToPersian(texts: List<String>): List<String> {
        val credentials = TranslationKeyStore.load(applicationContext)
            ?: throw IllegalStateException("Configure Azure Translator key and region in For Mom settings first.")
        return AzurePersianTranslator(credentials.translatorKey, credentials.region)
            .translateBatch(texts, sourceLanguage = "")
    }

    private fun httpGet(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 18_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val result = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("HTTP " + code)
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun extractVideoId(input: String): String? {
        val uri = runCatching { android.net.Uri.parse(input) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!(host == "youtu.be" || host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com"))) return null
        val id = when {
            host == "youtu.be" -> uri.lastPathSegment
            uri.path == "/watch" -> uri.getQueryParameter("v")
            uri.pathSegments.firstOrNull() == "embed" -> uri.pathSegments.getOrNull(1)
            uri.pathSegments.firstOrNull() == "shorts" -> uri.pathSegments.getOrNull(1)
            else -> null
        } ?: return null
        return id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    }

    private fun extractJsonObject(source: String, start: Int): String {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until source.length) {
            val ch = source[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return source.substring(start, i + 1)
                    }
                }
            }
        }
        throw IllegalStateException("YouTube player response was incomplete.")
    }
}
