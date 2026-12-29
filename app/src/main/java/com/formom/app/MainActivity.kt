package com.formom.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.formom.app.audio.AudioPlayer
import com.formom.app.bench.Benchmark
import com.formom.app.models.ModelCatalog
import com.formom.app.models.ModelManager
import com.formom.app.tts.PersianTts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var tvModelsStatus: TextView
    private lateinit var btnRetrySetup: Button
    private lateinit var tvPermissions: TextView
    private lateinit var btnPermissions: Button
    private lateinit var btnStartDubbing: Button
    private lateinit var btnFileMode: Button
    private lateinit var btnBenchmark: Button
    private lateinit var btnVoiceTest: Button
    private lateinit var tvLog: TextView
    private lateinit var btnShare: Button
    private lateinit var etMainYoutubeUrl: android.widget.EditText
    private lateinit var btnMainTranslate: Button

    private var modelsReady = false
    private var modelsInitializing = false
    private var modelError: String? = null
    private var busy = false
    private var lastShareText = ""

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateUi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvModelsStatus = findViewById(R.id.tvModelsStatus)
        btnRetrySetup = findViewById(R.id.btnRetrySetup)
        tvPermissions = findViewById(R.id.tvPermissions)
        btnPermissions = findViewById(R.id.btnPermissions)
        btnStartDubbing = findViewById(R.id.btnStartDubbing)
        btnFileMode = findViewById(R.id.btnFileMode)
        btnBenchmark = findViewById(R.id.btnBenchmark)
        btnVoiceTest = findViewById(R.id.btnVoiceTest)
        tvLog = findViewById(R.id.tvLog)
        btnShare = findViewById(R.id.btnShare)
        etMainYoutubeUrl = findViewById(R.id.etMainYoutubeUrl)
        btnMainTranslate = findViewById(R.id.btnMainTranslate)

        com.formom.app.pipeline.EngineDiagnostics.last(this)?.let { stage ->
            appendLog("Last engine stage: $stage")
        }

        btnRetrySetup.setOnClickListener { startModelInit() }
        btnPermissions.setOnClickListener { requestPermissionsAndOverlay() }
        btnStartDubbing.setOnClickListener { startDubbing() }
        btnFileMode.setOnClickListener {
            if (!busy) {
                if (!ensureModels()) return@setOnClickListener
                startActivity(Intent(this, FileDubbingActivity::class.java))
            }
        }
        btnBenchmark.setOnClickListener { runBenchmark() }
        btnVoiceTest.setOnClickListener { runVoiceTest() }
        btnShare.setOnClickListener { shareText(lastShareText) }
        btnMainTranslate.setOnClickListener {
            if (busy) return@setOnClickListener
            val input = etMainYoutubeUrl.text.toString()
            if (com.formom.app.youtube.YoutubeUrlParser.extractVideoId(input) == null) {
                Toast.makeText(this, R.string.youtube_main_bad_link, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (!ensureModels()) return@setOnClickListener
            startActivity(
                Intent(this, com.formom.app.youtube.YouTubeLinkActivity::class.java)
                    .putExtra(com.formom.app.youtube.YouTubeLinkActivity.EXTRA_URL, input)
            )
        }

        // First launch: verify and unpack the models that are built into the app.
        // This runs in the background, needs no internet, and is skipped on later launches.
        startModelInit()
    }

    override fun onResume() {
        super.onResume()
        updateUi()
    }

    private fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(this)

    private fun startModelInit() {
        if (modelsInitializing) return
        modelsInitializing = true
        modelsReady = false
        modelError = null
        updateUi()
        appendLog("Checking the built-in AI models…")
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    ModelManager.prepare(applicationContext) { stage ->
                        runOnUiThread {
                            if (modelsInitializing) tvModelsStatus.text = stage
                        }
                    }
                }
                modelsReady = true
                modelError = null
                appendLog(
                    if (result.reused) "Built-in AI models are ready (verified local copy reused). No internet is used."
                    else "Built-in AI models are unpacked and verified. For Mom works offline."
                )
            } catch (e: Exception) {
                val msg = e.message ?: "unknown error"
                modelError = msg
                modelsReady = false
                appendLog("Model setup failed: $msg")
                Toast.makeText(this@MainActivity, "Model setup failed: $msg", Toast.LENGTH_LONG).show()
            } finally {
                modelsInitializing = false
                updateUi()
            }
        }
    }

    private fun ensureModels(): Boolean {
        if (modelsReady) return true
        val msg = when {
            modelsInitializing -> "The built-in AI models are still being prepared. Please wait."
            modelError != null -> "The built-in AI models are not ready: $modelError"
            else -> "The built-in AI models are not ready. Tap Retry model setup."
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        appendLog(msg)
        return false
    }

    private fun updateUi() {
        tvModelsStatus.text = when {
            modelsInitializing ->
                "Preparing the built-in AI models… This happens only once and needs no internet."
            modelsReady ->
                "Built-in AI models are ready and verified. For Mom works offline."
            else ->
                "Could not prepare the built-in AI models: ${modelError ?: "unknown error"}"
        }
        btnRetrySetup.visibility =
            if (!modelsInitializing && !modelsReady) View.VISIBLE else View.GONE
        btnRetrySetup.isEnabled = !modelsInitializing

        tvPermissions.text = buildString {
            append("Floating button overlay: ")
            append(if (hasOverlayPermission()) "granted" else "NOT granted")
            append("\nAudio capture permission (called “microphone” by Android): ")
            append(if (hasRecordPermission()) "granted" else "NOT granted")
            append("\nNotifications: ")
            append(if (hasNotificationPermission()) "granted" else "NOT granted")
        }
        btnPermissions.visibility =
            if (hasOverlayPermission() && hasRecordPermission() && hasNotificationPermission()) View.GONE else View.VISIBLE

        btnStartDubbing.isEnabled = modelsReady && !busy
        btnStartDubbing.text = when {
            modelsInitializing -> "Preparing built-in models…"
            busy -> "Working…"
            !modelsReady -> "Models need attention"
            else -> "Live translation (YouTube / other app)"
        }
        btnMainTranslate.isEnabled = modelsReady && !busy
        btnFileMode.isEnabled = modelsReady && !busy
        btnBenchmark.isEnabled = modelsReady && !busy
        btnVoiceTest.isEnabled = modelsReady && !busy
    }

    private fun requestPermissionsAndOverlay() {
        val needed = ArrayList<String>()
        if (!hasRecordPermission()) needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission()) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
        if (!hasOverlayPermission()) {
            Toast.makeText(
                this,
                "Turn on “Display over other apps” for the For Mom app, then come back.",
                Toast.LENGTH_LONG
            ).show()
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        } else if (needed.isEmpty()) {
            appendLog("All permissions are granted.")
        }
    }

    private fun startDubbing() {
        if (busy) return
        if (!ensureModels()) return
        if (!hasRecordPermission() || !hasNotificationPermission() || !hasOverlayPermission()) {
            appendLog("Grant all permissions first, then tap Start again.")
            requestPermissionsAndOverlay()
            return
        }
        startActivity(Intent(this, CaptureConsentActivity::class.java))
    }

    private fun runBenchmark() {
        if (busy) return
        if (!ensureModels()) return
        busy = true
        updateUi()
        com.formom.app.pipeline.EngineDiagnostics.stage(this, "Benchmark starting")
        appendLog("Running benchmark (TinyASR → translation → Persian voice)… keep the screen on.")
        lifecycleScope.launch {
            val report = try {
                withContext(Dispatchers.IO) {
                    Benchmark.run(applicationContext) { stage ->
                        runOnUiThread { appendLog("Benchmark running: $stage …") }
                    }
                }
            } catch (e: Exception) {
                "Benchmark failed: ${e.message ?: "unknown error"}"
            } finally {
                busy = false
                updateUi()
            }
            lastShareText = report
            btnShare.visibility = View.VISIBLE
            appendLog(report)
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Benchmark on this phone")
                .setMessage(report)
                .setPositiveButton("Close", null)
                .setNeutralButton("Share") { _, _ -> shareText(report) }
                .show()
        }
    }

    private fun runVoiceTest() {
        if (busy) return
        if (!ensureModels()) return
        busy = true
        updateUi()
        appendLog("Synthesizing a Persian test sentence…")
        lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) {
                var tts: PersianTts? = null
                var player: AudioPlayer? = null
                try {
                    ModelManager.prepare(applicationContext)
                    val loaded = PersianTts.load(ModelManager.modelsDir(applicationContext), 2)
                    tts = loaded
                    val samples = loaded.synthesize("سلام. این یک آزمایش صدای فارسی برای برنامه فور مام است.")
                    if (samples.isEmpty()) {
                        "The Persian voice returned no audio."
                    } else {
                        val seconds = samples.size / loaded.sampleRate.toFloat()
                        val p = AudioPlayer()
                        player = p
                        p.start(loaded.sampleRate)
                        p.enqueue(samples, dropOld = false)
                        Thread.sleep((seconds * 1000).toLong() + 400)
                        String.format(java.util.Locale.US, "Played %.1f seconds of Persian speech.", seconds)
                    }
                } catch (e: Exception) {
                    "Voice test failed: ${e.message ?: "unknown error"}"
                } finally {
                    runCatching { player?.stop() }
                    runCatching { tts?.close() }
                }
            }
            busy = false
            updateUi()
            appendLog(message)
        }
    }

    private fun appendLog(message: String) {
        tvLog.text = message
    }

    private fun shareText(text: String) {
        if (text.isBlank()) return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "For Mom benchmark results")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(send, "Share results"))
        }.onFailure {
            Toast.makeText(this, "No app can share text on this phone.", Toast.LENGTH_LONG).show()
        }
    }
}
