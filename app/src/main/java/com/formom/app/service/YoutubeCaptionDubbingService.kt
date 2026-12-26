package com.formom.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.formom.app.MainActivity
import com.formom.app.R
import com.formom.app.audio.AudioPlayer
import com.formom.app.models.ModelManager
import com.formom.app.mt.MarianTranslator
import com.formom.app.overlay.OverlayController
import com.formom.app.tts.PersianTts
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Translates visible YouTube captions directly; it does not capture audio or screen video. */
class YoutubeCaptionDubbingService : Service() {
    private val loader = Executors.newSingleThreadExecutor()
    private val queue = ArrayBlockingQueue<String>(8)
    private lateinit var overlay: OverlayController
    @Volatile private var running = false
    @Volatile private var ready = false
    private var translator: MarianTranslator? = null
    private var tts: PersianTts? = null
    private var player: AudioPlayer? = null
    private var worker: Thread? = null
    private var lastCaption = ""

    override fun onCreate() {
        super.onCreate()
        createChannel()
        overlay = OverlayController(this) { stopSelf() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startMode()
            ACTION_CAPTION -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim()
                if (running && text.isNotEmpty()) enqueueCaption(text)
            }
            ACTION_STOP -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startMode() {
        if (running) return
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification("Starting YouTube caption translation…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        running = true
        overlay.show()
        overlay.setActive(true)
        overlay.showMessage("YouTube caption mode: turn captions on in YouTube.", 12_000)
        loader.execute {
            try {
                val dir = ModelManager.modelsDir(applicationContext)
                val mt = MarianTranslator.load(dir, 2)
                val voice = try { PersianTts.load(dir, 2) } catch (e: Exception) {
                    mt.close()
                    throw e
                }
                val audio = AudioPlayer()
                audio.start(voice.sampleRate)
                translator = mt
                tts = voice
                player = audio
                ready = true
                worker = Thread({ processLoop() }, "formom-youtube-captions").also { it.start() }
                overlay.showMessage("Ready. Play a YouTube video with captions enabled.", 7000)
                updateNotification("Live YouTube captions → Persian voice")
            } catch (e: Exception) {
                Log.e(TAG, "Could not load caption translation engines", e)
                overlay.showMessage("Caption translator could not load: ${e.message ?: "unknown error"}", 10_000)
                updateNotification("Could not load caption translation models")
                stopSelf()
            }
        }
    }

    @Synchronized
    private fun enqueueCaption(text: String) {
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty() || normalized == lastCaption) return
        lastCaption = normalized
        if (!queue.offer(normalized)) {
            queue.poll()
            queue.offer(normalized)
        }
    }

    private fun processLoop() {
        while (running) {
            val caption = try { queue.poll(250, TimeUnit.MILLISECONDS) }
            catch (_: InterruptedException) { break } ?: continue
            try {
                val translated = translator?.translate(caption).orEmpty().trim()
                if (translated.isBlank()) continue
                overlay.showSubtitle(translated, caption, 9000)
                val samples = tts?.synthesize(translated).orEmpty()
                if (samples.isNotEmpty()) player?.enqueue(samples, dropOld = true)
            } catch (e: Exception) {
                Log.w(TAG, "Caption segment failed", e)
            }
        }
    }

    override fun onDestroy() {
        running = false
        ready = false
        worker?.interrupt()
        runCatching { worker?.join(1500) }
        runCatching { player?.stop() }
        runCatching { translator?.close() }
        runCatching { tts?.close() }
        loader.shutdownNow()
        overlay.hideAll()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "YouTube caption dubbing", NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(message: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_for_mom)
        .setContentTitle("For Mom · YouTube captions")
        .setContentText(message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(
            this, 20, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ))
        .addAction(0, "Stop", PendingIntent.getService(
            this, 21, Intent(this, YoutubeCaptionDubbingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ))
        .build()

    private fun updateNotification(message: String) {
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message)) }
    }

    companion object {
        private const val TAG = "YouTubeCaptionDub"
        private const val CHANNEL_ID = "formom_youtube_captions"
        private const val NOTIFICATION_ID = 1002
        const val ACTION_START = "com.formom.app.youtube.START"
        const val ACTION_CAPTION = "com.formom.app.youtube.CAPTION"
        const val ACTION_STOP = "com.formom.app.youtube.STOP"
        const val EXTRA_TEXT = "caption_text"

        fun start(context: Context) {
            val intent = Intent(context, YoutubeCaptionDubbingService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun submitCaption(context: Context, text: String) {
            val intent = Intent(context, YoutubeCaptionDubbingService::class.java)
                .setAction(ACTION_CAPTION).putExtra(EXTRA_TEXT, text)
            runCatching { context.startService(intent) }
        }
    }
}
