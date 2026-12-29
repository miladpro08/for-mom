package com.formom.app.youtube

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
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
import com.formom.app.R
import com.formom.app.audio.AudioPlayer
import com.formom.app.models.ModelManager
import com.formom.app.mt.MarianTranslator
import com.formom.app.tts.PersianTts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Mode A: YouTube link -> Persian subtitles + Persian voice.
 *
 * Steps: read the public caption track, translate caption lines (Persian directly, English with
 * the bundled Marian model, other languages with YouTube's Persian caption translation), then
 * play the video in an embedded player and speak each Persian line at its caption time.
 * The full translated list is ready before playback starts, so long videos do not build up a
 * growing speech backlog.
 */
class YouTubeLinkActivity : AppCompatActivity() {

    private lateinit var etUrl: EditText
    private lateinit var btnTranslate: Button
    private lateinit var btnOpenYouTube: Button
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var tvPersian: TextView
    private lateinit var tvOriginal: TextView
    private lateinit var tvTranscript: TextView
    private lateinit var webView: WebView

    private var loadJob: Job? = null
    private var busy = false
    private var videoId: String = ""

    private var cues: List<CaptionCue> = emptyList()
    private var cursor: CaptionCursor? = null
    @Volatile private var playing = false
    @Volatile private var generation = 0
    private var lastPlayerSeconds = 0.0

    private var tts: PersianTts? = null
    private var translator: MarianTranslator? = null
    private var voicePlayer: AudioPlayer? = null
    private val dubExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "youtube-fa-dub") }
    private val clearRequested = AtomicBoolean(false)

    private val bridge = object {
        @JavascriptInterface
        fun onTime(seconds: Double) {
            if (!seconds.isFinite()) return
            val gen = generation
            val timeMs = (seconds * 1000.0).toLong()
            val jumped = abs(seconds - lastPlayerSeconds) > 2.5
            lastPlayerSeconds = seconds
            if (clearRequested.compareAndSet(true, false)) {
                cursor?.reset()
                lastPlayerSeconds = seconds
            }
            submitDub {
                if (gen != generation) return@submitDub
                val currentCursor = cursor ?: return@submitDub
                if (jumped) {
                    currentCursor.seek(timeMs)
                }
                if (!playing) return@submitDub
                val due = currentCursor.advance(timeMs)
                if (due.isEmpty()) return@submitDub
                for (cue in due) {
                    runOnUiThread {
                        if (gen == generation && !isFinishing) showSubtitle(cue)
                    }
                    val voice = tts ?: continue
                    val player = voicePlayer ?: continue
                    val samples = runCatching { voice.synthesize(cue.text) }.getOrNull() ?: continue
                    player.enqueue(samples, dropOld = true)
                }
            }
        }

        @JavascriptInterface
        fun onPlay() {
            val gen = generation
            playing = true
            lastPlayerSeconds = 0.0
            submitDub {
                if (gen != generation) return@submitDub
                val voice = tts ?: return@submitDub
                val player = voicePlayer
                if (player != null) player.start(voice.sampleRate)
            }
        }

        @JavascriptInterface
        fun onPause() {
            playing = false
            submitDub { runCatching { voicePlayer?.stop() } }
        }

        @JavascriptInterface
        fun onSeeked() {
            clearRequested.set(true)
        }

        @JavascriptInterface
        fun onPlayerError(code: Int) {
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                status.text = getString(R.string.youtube_embed_error, code)
                btnOpenYouTube.visibility = View.VISIBLE
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_youtube_link)

        etUrl = findViewById(R.id.etYoutubeUrl)
        btnTranslate = findViewById(R.id.btnYoutubeTranslate)
        btnOpenYouTube = findViewById(R.id.btnOpenYoutube)
        progress = findViewById(R.id.progressYoutube)
        status = findViewById(R.id.tvYoutubeStatus)
        tvPersian = findViewById(R.id.tvYoutubePersian)
        tvOriginal = findViewById(R.id.tvYoutubeOriginal)
        tvTranscript = findViewById(R.id.tvYoutubeTranscript)
        webView = findViewById(R.id.youtubePlayer)

        configureWebView()
        val initial = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (initial.isNotBlank()) etUrl.setText(initial)
        btnTranslate.setOnClickListener { startTranslation() }
        btnOpenYouTube.setOnClickListener { openInYouTube() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(bridge, "ForMomBridge")
        webView.visibility = View.GONE
    }

    private fun startTranslation() {
        if (busy) return
        val id = YoutubeUrlParser.extractVideoId(etUrl.text.toString())
        if (id == null) {
            status.text = getString(R.string.youtube_bad_link)
            return
        }
        busy = true
        videoId = id
        stopDubbing()
        btnTranslate.isEnabled = false
        btnOpenYouTube.visibility = View.GONE
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        webView.visibility = View.GONE
        tvPersian.text = ""
        tvOriginal.text = ""
        tvTranscript.text = ""
        status.text = getString(R.string.youtube_starting)
        lastPlayerSeconds = 0.0

        loadJob = lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val captions = YoutubeCaptions()
                    val tracks = captions.fetchTracks(id)
                    val selection = CaptionSelector.select(tracks)
                        ?: throw YoutubeCaptionsException(getString(R.string.youtube_no_captions))
                    publish { status.text = getString(R.string.youtube_found_track, selection.sourceLanguage) }
                    val rawCues = captions.fetchVtt(selection.url)
                        .filter { CaptionParser.isSpeakable(it.text) }
                    if (rawCues.isEmpty()) {
                        throw YoutubeCaptionsException(getString(R.string.youtube_no_captions))
                    }
                    publish {
                        progress.isIndeterminate = false
                        progress.max = rawCues.size
                        progress.progress = 0
                        status.text = getString(R.string.youtube_loading_models)
                    }

                    ModelManager.prepare(applicationContext)
                    val dir = ModelManager.modelsDir(applicationContext)
                    val voice = PersianTts.load(dir, 2)
                    val mt = if (selection.mode == TranslationMode.LOCAL_EN) {
                        try {
                            MarianTranslator.load(dir, 2)
                        } catch (e: Exception) {
                            runCatching { voice.close() }
                            throw e
                        }
                    } else {
                        null
                    }
                    try {
                        val translated = translateCues(rawCues, selection, mt) { done ->
                            publish {
                                progress.progress = done
                                status.text = getString(R.string.youtube_translating, done, rawCues.size)
                            }
                        }
                        TranslatedJob(translated, voice, mt, selection)
                    } catch (e: Exception) {
                        runCatching { voice.close() }
                        runCatching { mt?.close() }
                        throw e
                    }
                }
                onTranslated(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                stopDubbing()
                status.text = e.message ?: getString(R.string.youtube_generic_error)
                progress.visibility = View.GONE
            } finally {
                busy = false
                btnTranslate.isEnabled = true
                loadJob = null
            }
        }
    }

    private data class TranslatedJob(
        val cues: List<CaptionCue>,
        val voice: PersianTts,
        val mt: MarianTranslator?,
        val selection: CaptionSelection
    )

    private fun translateCues(
        rawCues: List<CaptionCue>,
        selection: CaptionSelection,
        mt: MarianTranslator?,
        onProgress: (Int) -> Unit
    ): List<CaptionCue> {
        val cache = HashMap<String, String>()
        val out = ArrayList<CaptionCue>(rawCues.size)
        for ((index, cue) in rawCues.withIndex()) {
            val persian = cache.getOrPut(cue.text) {
                when (selection.mode) {
                    TranslationMode.DIRECT_FA, TranslationMode.YOUTUBE_FA ->
                        PersianText.normalize(cue.text)
                    TranslationMode.LOCAL_EN -> {
                        val model = mt ?: throw IllegalStateException(
                            getString(R.string.youtube_translation_failed)
                        )
                        val pieces = PersianText.splitForTranslation(cue.text)
                        val joined = pieces.joinToString(" ") { part ->
                            model.translate(part).trim()
                        }
                        PersianText.normalize(joined)
                    }
                }
            }
            val text = persian.ifBlank { cue.text }
            out.add(CaptionCue(cue.startMs, cue.endMs, text))
            if (index % 5 == 4 || index == rawCues.lastIndex) onProgress(index + 1)
        }
        return out
    }

    private fun onTranslated(job: TranslatedJob) {
        if (isFinishing) {
            runCatching { job.voice.close() }
            runCatching { job.mt?.close() }
            return
        }
        cues = job.cues
        cursor = CaptionCursor(cues)
        tts = job.voice
        translator = job.mt
        voicePlayer = AudioPlayer()
        progress.visibility = View.GONE
        btnOpenYouTube.visibility = View.VISIBLE
        status.text = getString(R.string.youtube_ready, cues.size, describeMode(job.selection))
        tvPersian.text = getString(R.string.youtube_press_play)
        tvOriginal.text = ""
        val preview = StringBuilder()
        for (cue in cues.take(200)) preview.append(cue.text).append("\n\n")
        if (cues.size > 200) preview.append(getString(R.string.youtube_list_truncated))
        tvTranscript.text = preview.toString().trim()
        webView.visibility = View.VISIBLE
        showPlayer(videoId)
    }

    private fun describeMode(selection: CaptionSelection): String = when (selection.mode) {
        TranslationMode.DIRECT_FA -> getString(R.string.youtube_mode_direct)
        TranslationMode.LOCAL_EN -> getString(R.string.youtube_mode_local)
        TranslationMode.YOUTUBE_FA -> getString(R.string.youtube_mode_youtube, selection.sourceLanguage)
    }

    private fun publish(block: () -> Unit) {
        runOnUiThread { if (!isFinishing) block() }
    }

    /** Queues voice work; the executor may already be shut down while the page is closing. */
    private fun submitDub(block: () -> Unit) {
        try {
            dubExecutor.execute(block)
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            // The screen is closing. Nothing to play.
        }
    }

    private fun showSubtitle(cue: CaptionCue) {
        tvPersian.text = cue.text
    }

    private fun showPlayer(id: String) {
        val html = """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>html,body,#player{margin:0;width:100%;height:100%;background:#000;overflow:hidden}</style>
            </head><body><div id="player"></div>
            <script>
              var tag = document.createElement('script');
              tag.src = 'https://www.youtube.com/iframe_api';
              document.head.appendChild(tag);
              var player;
              function onYouTubeIframeAPIReady() {
                player = new YT.Player('player', {
                  width: '100%', height: '100%', videoId: '$id',
                  playerVars: { playsinline: 1, rel: 0 },
                  events: {
                    onReady: function() {
                      setInterval(function() {
                        try {
                          if (player && player.getPlayerState() === 1) {
                            ForMomBridge.onTime(player.getCurrentTime());
                          }
                        } catch (e) {}
                      }, 250);
                    },
                    onStateChange: function(e) {
                      if (e.data === 1) ForMomBridge.onPlay();
                      else if (e.data === 2 || e.data === 0) ForMomBridge.onPause();
                    },
                    onError: function(e) { ForMomBridge.onPlayerError(e.data); }
                  }
                });
              }
            </script></body></html>
        """.trimIndent()
        webView.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null)
    }

    private fun openInYouTube() {
        val id = videoId.ifBlank { YoutubeUrlParser.extractVideoId(etUrl.text.toString()) ?: return }
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(YoutubeUrlParser.watchUrl(id))))
        }
    }

    private fun stopDubbing() {
        generation++
        playing = false
        clearRequested.set(false)
        val oldPlayer = voicePlayer
        val oldVoice = tts
        val oldTranslator = translator
        voicePlayer = null
        tts = null
        translator = null
        cursor = null
        cues = emptyList()
        lastPlayerSeconds = 0.0
        runCatching { oldPlayer?.stop() }
        if (oldVoice != null || oldTranslator != null) {
            dubExecutor.execute {
                runCatching { oldPlayer?.stop() }
                runCatching { oldVoice?.close() }
                runCatching { oldTranslator?.close() }
            }
        }
        tvPersian.text = ""
        tvOriginal.text = ""
    }

    override fun onDestroy() {
        loadJob?.cancel()
        stopDubbing()
        runCatching {
            webView.removeJavascriptInterface("ForMomBridge")
            webView.stopLoading()
            webView.destroy()
        }
        dubExecutor.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "youtube_url"
    }
}
