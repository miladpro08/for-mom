# For Mom

Standalone Android app (package `com.formom.app`, Android 10+) that turns supported app playback into spoken Persian dubbing in near real time. It captures **internal playback audio**, never the microphone. The original on-device translation remains available offline; optional Azure AI Translator translates each recognized transcript segment directly from its detected source language to Persian, and Azure Speech can provide a neural Persian voice.

- Live dubbing with a floating start/stop button, Persian subtitle overlay and spoken Persian dub
- File-dubbing mode for videos and audio files on the phone
- On-phone benchmark screen (ASR, translation, TTS, end-to-end)
- No root or PC required; online translation is optional and sends transcript text (not captured audio) to Azure over HTTPS

**Download APK:** https://github.com/miladpro08/for-mom/releases/latest

 > Status: Azure integration is in development; this branch is not yet a tested release.
> The current feature branch is undergoing compile/unit-test checks. No APK is being built at this
> intermediate stage, and no physical-phone YouTube playback test has been completed.

## What it does

```
other app playback ──► Android playback capture (MediaProjection, internal audio)
        │
        ▼
  Silero VAD ──► Whisper tiny (multilingual, int8) ──► language routing
                                                          │
                     ┌────────────────────────────────────┼─────────────────────┐
                     ▼
       detected source-language transcript
                     │
          ┌──────────┴───────────┐
          ▼                      ▼
 Azure Translator direct    offline fallback
 source → Persian           English bridge → Persian
          └──────────┬───────────┘
                     ▼
                            Persian subtitle overlay
                                      +
                            Azure Persian neural voice (optional) or Piper offline TTS → AudioTrack
```

The original video keeps playing. The dub is played over it; the app never pauses the source app.
For Mom's own audio is marked not capturable (`allowAudioPlaybackCapture=false` plus
`ALLOW_CAPTURE_BY_NONE`), so the dubbed voice never feeds back into the recognizer.

## Requirements and limits

- Android 10 (API 29) or newer, non-rooted. Build contains `arm64-v8a` and `armeabi-v7a`.
- **Android permits capture, but each app can opt out.** Apps that block playback capture
  (often DRM video/music apps such as Netflix or Spotify, or apps with `allowAudioPlaybackCapture="false"`)
  deliver silence. Apps targeting Android 9 or older are also not capturable by this API.
  For Mom cannot promise support for every app.
- If the captured stream is exact silence for 6 seconds, For Mom shows:
  “No internal audio for 6 s. This app may block playback capture, or playback is paused.”
- **Language coverage:** Whisper tiny detects/transcribes many languages. With an Azure Translator key and region configured, each non-Persian transcript segment is translated directly from its detected source language to Persian. An optional Azure Speech key enables the Dilara neural Persian voice; without it, the existing offline Piper voice is used. Without a key, the original offline English-bridge/Marian path remains available. Persian speech is passed through to the Persian voice.
- Near real time is best effort. Speech is dubbed in VAD segments (up to 6 s, cut at pauses).
  If speech comes faster than the phone can process, the oldest waiting segment is dropped to
  keep the dub close to the video. On Snapdragon 855 expect usable but not instant results;
  measure with the benchmark.
- Live dubbing output is spoken over the original audio; the original is not muted or replaced.
- File mode decodes and dubs sequentially before playback, so long files can take a while.
- The APK is signed with the Android debug key (personal use). Future versions built the same
  way will install over it.

## Install and first run

1. On the phone, open https://github.com/miladpro08/for-mom/releases/latest and download
   the latest For Mom release APK (package `com.formom.app`; install it over the existing app without uninstalling).
2. Open the file. If Android asks, allow “Install unknown apps” for the browser/file manager.
3. Open **For Mom**.
4. **Step 1 – Download models.** Tap *Download models* (about 251–264 MB). Keep this screen
   open on Wi-Fi until it finishes. The app verifies every file size.
5. **Step 2 – Permissions.** Tap *Grant permissions*:
   - Allow **Notifications** (Android 13+).
   - Allow **Microphone / Audio capture**. Android calls the `RECORD_AUDIO` permission
     “microphone”; For Mom uses it only for internal playback capture and never opens the microphone.
   - Turn on **Display over other apps** for the For Mom app (needed for the floating button and subtitles).
6. **Step 3 – Test.** Tap *Test Persian voice* to check the offline Persian voice.

## Live dubbing

1. Optional: tap **Configure Azure translation and Persian voice** and enter an Azure Translator key and region. Add an Azure Speech key to enable the neural Persian voice. Credentials are encrypted with Android Keystore. Azure usage may incur charges. Without Azure credentials, internal-audio dubbing uses the existing offline translator and Piper voice.
2. In For Mom tap **Start live voice dubbing (YouTube / other apps)**.
3. Android shows its screen-capture consent dialog. For Mom uses that consent **only to capture
   internal audio**; it does not create a virtual display and does not record the screen.
   Tap **Allow / Start now**.
4. Wait for “Listening to internal audio…”. A round floating button appears (red ■ = active).
5. Open YouTube (or another app that permits playback capture) and start playback. For Mom transcribes short speech segments, translates them to Persian, and speaks the Persian dub; subtitles are only a visual aid. Persian subtitles appear at the bottom and the
   Persian voice is spoken. The original keeps playing.
6. Tap the floating **■** button to stop the dub (the button turns green ▶). Tap **▶** to start
   again; Android asks for capture consent again.
7. To remove the floating button and stop the service completely, tap **Stop** in the For Mom
   notification. Drag the floating button to move it.
8. If a source app blocks capture, the overlay reports it after 6 seconds of silence. Try another
   app, or use file mode for files you own.

## File dubbing

Tap **Dub a file (video or audio)…**, pick a file, and wait while For Mom decodes its audio track,
detects speech segments, translates and synthesizes the dub. It then plays the original with
Persian subtitles, original-line captions and scheduled Persian voice. A transcript list is shown
under the player. For video files the video is shown; for audio files only the original sound plays.

## Benchmark (Xiaomi Mi 9T Pro)

The **Benchmark models on this phone** button runs the complete chain on a bundled 6.6 s English
speech clip (1 warm-up + 3 measured runs) and reports:

- device, Android version, ABI, CPU core count
- per-run and average milliseconds for Whisper ASR, Whisper translate pass, Marian translation, Persian TTS
- end-to-end time and real-time factor (end-to-end time ÷ audio length; below 1.00 = faster than real time)
- detected language, transcript, Persian text and generated speech length

Tap **Share** in the result dialog and send the text back (for example to this chat).

Reference run in the cloud sandbox (x86_64, 2 CPU threads, same model files — **not a phone**):
ASR 0.62 s, translation 0.47 s, TTS 1.76 s for a 6.62 s clip (end-to-end 2.85 s, RTF ≈ 0.43).
This is only a correctness/timing sanity check; the Mi 9T Pro numbers are not known yet.

Unit-level sandbox checks that passed:

- Gradle unit tests (16): BPE tokenizer parity with Hugging Face `tokenizers` on the real
  `tokenizer_source.json` (6 sentences + Persian decode vectors), streaming resampler, hallucination
  filter, Persian text chunking, model folder checks, model URL lists.
- Python end-to-end run with the same model files: English WAV → Whisper (`lang=en`, correct
  transcript) → Marian en-fa → Piper Persian TTS → audio.

Not verified remotely: actual on-device capture from other apps, Android permission/capture dialogs,
overlay behaviour, audio output quality and MIUI-specific restrictions.

## Models (downloaded on first run)

| Component | Model | Files / size | Source |
|---|---|---|---|
| Speech recognition + language ID + translate-to-English | Whisper tiny multilingual, int8 (sherpa-onnx export) | 3 files, 103.6 MB (archive 116.2 MB fallback) | Hugging Face `csukuangfj/sherpa-onnx-whisper-tiny` (main), `hf-mirror.com` and k2-fsa/sherpa-onnx releases (`asr-models`, fallback) |
| Voice activity detection | Silero VAD | 0.64 MB | k2-fsa/sherpa-onnx releases |
| Persian speech synthesis | Piper `fa_IR-gyro-medium` int8 + espeak-ng data | archive 21.0 MB (model 18.3 MB) | k2-fsa/sherpa-onnx releases (`tts-models`) |
| English → Persian translation | `omid1989ahmadi/marian-en-fa` int8 ONNX (encoder, decoder, decoder-with-past, tokenizers) | 5 files, 125.8 MB | Hugging Face (main), `hf-mirror.com` |
| Engine | sherpa-onnx v1.13.5 (JitPack) + ONNX Runtime Android 1.27.0 | in APK | JitPack / Maven Central |

Total download ≈ 251 MB (Whisper direct files 103.6 MB) or up to 264 MB with the Whisper archive
fallback. Stored under the app's private files directory; the download also needs about 300 MB
of extra free space. If one source fails, the app tries the next source and resumes a dropped
connection from the last saved byte. In offline mode, no network is used after models are installed. When Azure is configured, transcript text is sent to Azure Translator and translated text is sent to Azure Speech for synthesis; captured source audio stays on the phone. See [NOTICE.md](NOTICE.md) for licenses and attribution.

## Privacy and permissions

| Permission | Why |
|---|---|
| `INTERNET` | Model downloads; optional Azure text translation and Persian speech synthesis |
| `RECORD_AUDIO` | Required by Android for playback capture (`AudioPlaybackCaptureConfiguration`); microphone is never opened |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Keep live dubbing running while another app is in front |
| `POST_NOTIFICATIONS` | Show the ongoing dubbing notification |
| `SYSTEM_ALERT_WINDOW` | Floating start/stop button and subtitle overlay |
| `WAKE_LOCK` (declared, not required in code) | Available for future use |

- No microphone access, no screen video capture (no `VirtualDisplay`), no analytics, and no app-owned server. Azure cloud services are contacted only when configured.
- Captured audio is processed in memory and never stored.
- File mode uses the system file picker and only reads the file you select.

## Build from source

Requirements: JDK 17, Gradle 8.7, Android SDK platform 34 + build-tools 34.0.0.

```bash
# The benchmark speech clip is fetched from the Whisper model release:
mkdir -p app/src/main/assets
curl -sSL -o /tmp/whisper-tiny.tar.bz2 https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2
tar xjf /tmp/whisper-tiny.tar.bz2 -C /tmp sherpa-onnx-whisper-tiny/test_wavs/0.wav
cp /tmp/sherpa-onnx-whisper-tiny/test_wavs/0.wav app/src/main/assets/benchmark_en.wav

gradle testDebugUnitTest
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

To also run the real-tokenizer parity test locally, point it at a folder that contains
`tokenizer_source.json` (from the translation model):

```bash
gradle testDebugUnitTest -Dmarian.dir=/path/to/marian
```

GitHub Actions (`.github/workflows/android.yml`) builds APK artifacts on its configured release branches. The Azure feature branch has a separate tests-only workflow (`.github/workflows/azure-tests.yml`) that runs unit tests without building an APK. The Gradle wrapper JAR and benchmark WAV are not stored in the repository; CI fetches the WAV and installs Gradle 8.7.

### Project layout

```
app/src/main/java/com/formom/app/
  MainActivity.kt            setup, permissions, model download, benchmark, voice test
  CaptureConsentActivity.kt  Android capture consent, starts DubbingService
  FileDubbingActivity.kt     file picker, decode, prepare, synced playback
  service/DubbingService.kt  foreground service, MediaProjection lifecycle, overlay + pipeline
  overlay/OverlayController.kt  draggable start/stop bubble and subtitle window
  audio/PlaybackCapture.kt   AudioPlaybackCapture AudioRecord, 16 kHz mono output, silence detection
  audio/AudioPlayer.kt       AudioTrack playback, allowed-capture = none (no feedback)
  audio/AudioFileDecoder.kt  MediaExtractor + MediaCodec → 16 kHz mono
  audio/StreamingResampler.kt, WavUtils.kt
  pipeline/Engines.kt, DubProcessor.kt, SessionPipeline.kt
  asr/WhisperAsr.kt          sherpa-onnx OfflineRecognizer wrapper
  mt/MarianTokenizer.kt      SentencePiece-BPE tokenizer in Kotlin
  mt/MarianTranslator.kt     ONNX Runtime greedy decoder with KV cache
  tts/PersianTts.kt          sherpa-onnx OfflineTts wrapper
  vad/SpeechSegmenter.kt     Silero VAD wrapper
  models/ModelCatalog.kt, ModelManager.kt  URLs, sizes, download/verify/extract
  bench/Benchmark.kt         on-phone benchmark
app/src/test/java/...        unit tests
app/src/main/assets/benchmark_en.wav  benchmark speech clip
```

## Device test checklist (for the Mi 9T Pro, Android 11)

1. Install the release APK and finish steps 1–6 above.
2. Run **Benchmark models on this phone**, then **Share** the result.
3. Tap **Start internal-audio dubbing**, approve Android's capture dialog, open YouTube (a normal
   non-DRM video), play it, and check: subtitles appear, Persian voice is audible, original audio
   keeps playing, dub does not repeat itself (no feedback loop).
4. Tap the floating ■ button while the video plays: dubbing stops, button turns ▶. Tap ▶ and
   approve consent again: dubbing resumes.
5. Try an app that blocks capture (for example Spotify or Netflix). After 6 seconds without audio
   For Mom must show the “No internal audio…” message. Report which app and what appears.
6. In For Mom open **Dub a file**, pick a short MP4 or MP3, wait, and check original playback,
   subtitles and voice.
7. Report: phone model, Android version, benchmark text, which apps worked, which were blocked,
   and any crash or wrong subtitle. Logs can be captured with `adb logcat` if a PC is available;
   otherwise a screenshot of the status text helps.
