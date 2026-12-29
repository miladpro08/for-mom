# For Mom

Standalone Android app (package `com.formom.app`, Android 10+) that dubs speech from
other apps into Persian in near real time, fully offline after a one-time model download.
It captures **internal playback audio**, never the microphone.

- Live dubbing with a floating start/stop button, Persian subtitle overlay and spoken Persian dub
- File-dubbing mode for videos and audio files on the phone
- On-phone benchmark screen (ASR, translation, TTS, end-to-end)
- No root, no PC, no account, no telemetry; no network use after models are installed

**Download APK:** https://github.com/miladpro08/for-mom/releases/latest

> Status: v1.1.0 uses **TinyASR as the only speech-recognition engine**. It was compiled and tested
> with real English and Persian audio through the same native library and Kotlin bridge that the
> APK contains, on the build machine (x86_64). It has **not yet been run on a physical phone**.
> See [TEST_REPORT.md](TEST_REPORT.md) for exactly what was and was not tested.

## What it does

```
other app playback ──► Android playback capture (MediaProjection, internal audio)
        │
        ▼
  TinyASR live stream (Silero VAD inside TinyASR + tinylid language ID)
        │  English or Persian
        ├── Persian ──► use transcript directly
        └── English ──► Marian en→fa
                              │
                              ▼
                    Persian subtitle overlay
                              +
                    Persian Piper voice (offline TTS) → AudioTrack
```

The original video keeps playing. The dub is played over it; the app never pauses the source app.
For Mom's own audio is marked not capturable (`allowAudioPlaybackCapture=false` plus
`ALLOW_CAPTURE_BY_NONE`), so the dubbed voice never feeds back into the recognizer.

File mode keeps the Silero VAD segmenter: decoded audio is cut into speech segments, and each
segment is recognized with TinyASR's full-context file transcription.

## Speech recognition: TinyASR only

- Engine: [TinyASR](https://github.com/dkaraush/tinyasr) pinned to commit
  `ded454fb883c967cbb970a866170ada4b7f85fc9`, built from source in CI for `arm64-v8a` and
  `armeabi-v7a` (`libtinyasr_jni.so`, C API from `native/tinyasr_jni/tinyasr_jni.c`).
- Model: `en-fa.tzf` (INT4, one model with **English and Persian**), downloaded at first run.
- Language choice: `tinylid` spoken language ID (`tinylid.bin`, limited to `en` and `fa`).
- Live dubbing: streaming session with live partial text (open sentence), commit events and
  end-of-turn detection; utterance end is also detected by relative silence (1 s) and a 15 s cap.
- File dubbing: full-context transcription of each VAD segment.
- Removed in 1.1.0: Whisper models, Whisper inference code, Whisper translate-to-English pass,
  Whisper downloader and any Whisper files on the phone (deleted on update).
- Source languages: **English and Persian only**. Other languages are not recognized (there is no
  Whisper translate pivot any more). Output is always Persian.

## Requirements and limits

- Android 10 (API 29) or newer, non-rooted. APK contains `arm64-v8a` and `armeabi-v7a`.
- **Android permits capture, but each app can opt out.** Apps that block playback capture
  (often DRM video/music apps such as Netflix or Spotify) deliver silence. Apps targeting Android 9
  or older are also not capturable by this API.
- If the captured stream is exact silence for 6 seconds, For Mom shows:
  “No internal audio for 6 s. This app may block playback capture, or playback is paused.”
- Near real time is best effort. Utterances are translated and dubbed in order; if speech comes
  faster than the phone can process, the oldest waiting utterance or audio chunk is dropped to keep
  the dub close to the video. Measure on your phone with the benchmark.
- Live dubbing output is spoken over the original audio; the original is not muted or replaced.
- File mode decodes and dubs sequentially before playback, so long files can take a while.
- The APK is signed with the Android debug key (personal use).

## Install and first run

1. On the phone, open https://github.com/miladpro08/for-mom/releases/latest and download
   `for-mom-1.1.0.apk` (package `com.formom.app`).
2. Open the file. If Android asks, allow “Install unknown apps” for the browser/file manager.
3. Open **For Mom**.
4. **Step 1 – Download models.** Tap *Download models* (about 184 MB). Keep this screen open on
   Wi-Fi until it finishes. Every file is checked: SHA-256 on the download and exact size after
   unpacking. A dropped connection resumes; a damaged file is downloaded again.
5. **Step 2 – Permissions.** Tap *Grant permissions*:
   - Allow **Notifications** (Android 13+).
   - Allow **Microphone / Audio capture**. Android calls the `RECORD_AUDIO` permission
     “microphone”; For Mom uses it only for internal playback capture and never opens the microphone.
   - Turn on **Display over other apps** for the For Mom app (floating button and subtitles).
6. **Step 3 – Test.** Tap *Test Persian voice* to check the offline Persian voice.

## Live dubbing

1. In For Mom tap **Start internal-audio dubbing**.
2. Android shows its screen-capture consent dialog. For Mom uses that consent **only to capture
   internal audio**; it does not create a virtual display and does not record the screen.
   Tap **Allow / Start now**.
3. Wait for “Listening to internal audio…”. A round floating button appears (red ■ = active).
4. Open the video/audio app and start playback. The open sentence appears in the subtitle bubble
   while the speaker talks, then the Persian subtitle and spoken Persian dub follow.
5. Tap the floating **■** button to stop the dub (the button turns green ▶). Tap **▶** to start
   again; Android asks for capture consent again.
6. To remove the floating button and stop the service completely, tap **Stop** in the For Mom
   notification. Drag the floating button to move it.
7. If a source app blocks capture, the overlay reports it after 6 seconds of silence. Try another
   app, or use file mode for files you own.

## File dubbing

Tap **Dub a file (video or audio)…**, pick a file, and wait while For Mom decodes its audio track,
detects speech segments, recognizes them with TinyASR, translates and synthesizes the dub. It then
plays the original with Persian subtitles, original-line captions and scheduled Persian voice.
A transcript list is shown under the player.

## Benchmark

The **Benchmark models on this phone** button runs the complete chain on bundled English (6.6 s) and
Persian (9.5 s) clips (English: 1 warm-up + 3 measured runs) and reports device, Android version,
ABI, CPU cores, per-run and average milliseconds for TinyASR, Marian translation and Persian TTS,
end-to-end time and real-time factor, detected language, transcript, Persian text, generated speech
length and Java heap use. Tap **Share** in the result dialog and send the text back.

Sandbox reference (x86_64, 2 threads, **not a phone**) — see [TEST_REPORT.md](TEST_REPORT.md):
TinyASR English 0.34–0.42 s, Persian 0.36–0.37 s for 6.6 s / 9.5 s clips; end-to-end with
translation and TTS not measurable on the sandbox because the TTS engine runs only on Android.

## Models (downloaded on first run)

| Component | Model | Files / size | Source |
|---|---|---|---|
| Speech recognition + built-in Silero VAD | TinyASR `en-fa.tzf` (English + Persian, INT4) | 34.6 MB (30.1 MB gz) | `dkaraush/tinyasr` at pinned commit `ded454f` (`models/`) |
| TinyASR Silero VAD | `silero_vad.onnx` (v5/v6) | 2.2 MB (1.9 MB gz) | same |
| Language ID | `tinylid.bin` | 4.4 MB (3.9 MB gz) | same |
| Paragraph model | `tinypar.tpar` | 0.8 MB (0.7 MB gz) | same |
| Voice activity detection (file mode segmenter) | Silero VAD (sherpa-onnx) | 0.64 MB | k2-fsa/sherpa-onnx releases |
| Persian speech synthesis | Piper `fa_IR-gyro-medium` int8 + espeak-ng data | archive 21.0 MB (model 18.3 MB) | k2-fsa/sherpa-onnx releases (`tts-models`) |
| English → Persian translation | `omid1989ahmadi/marian-en-fa` int8 ONNX (encoder, decoder, decoder-with-past, tokenizers) | 5 files, 125.8 MB | Hugging Face (main), `hf-mirror.com` |
| Native libraries in APK | TinyASR (built from source in CI), sherpa-onnx v1.13.5, ONNX Runtime Android 1.27.0 | in APK | GitHub / JitPack / Maven Central |

Total download ≈ 184 MB. Stored under the app's private files directory. If one source fails, the app
tries the next source and resumes a dropped connection from the last saved byte. Existing model
files are never downloaded again. Obsolete Whisper files from 1.0.x are deleted automatically.
After installation no network is used. See [NOTICE.md](NOTICE.md) for licenses and attribution.

## Privacy and permissions

| Permission | Why |
|---|---|
| `INTERNET` | Model download only |
| `RECORD_AUDIO` | Required by Android for playback capture (`AudioPlaybackCaptureConfiguration`); microphone is never opened |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Keep live dubbing running while another app is in front |
| `POST_NOTIFICATIONS` | Show the ongoing dubbing notification |
| `SYSTEM_ALERT_WINDOW` | Floating start/stop button and subtitle overlay |
| `WAKE_LOCK` (declared, not required in code) | Available for future use |

- No microphone access, no screen video capture (no `VirtualDisplay`), no analytics, no servers.
- Captured audio is processed in memory and never stored.
- File mode uses the system file picker and only reads the file you select.

## Build from source

Requirements: JDK 17, Gradle 8.7, Android SDK platform 34 + build-tools 34.0.0, Android NDK
27.0.12077973, Rust stable with targets `aarch64-linux-android` and `armv7-linux-androideabi`.

The GitHub Actions workflow (`.github/workflows/android.yml`) does everything:

1. checks out this repository and TinyASR at pinned commit `ded454fb883c967cbb970a866170ada4b7f85fc9`;
2. builds `libtinyasr_jni.so` for the host and runs the unit tests with real English and Persian
   clips through that library;
3. builds `libtinyasr_jni.so` for `arm64-v8a` and `armeabi-v7a` into `app/src/main/jniLibs`;
4. builds the release APK, checks the APK archive (TinyASR library present for both ABIs, no
   Whisper files), uploads it and publishes the GitHub Release.

Local unit tests without native tests:

```bash
gradle testDebugUnitTest
```

Local native integration tests (optional):

```bash
cargo build --release --manifest-path third_party/tinyasr/Cargo.toml --features c-api
JNI_INC="$(dirname "$(dirname "$(readlink -f "$(which javac)")")")/include"
gcc -shared -fPIC -O2 -I"$JNI_INC" -I"$JNI_INC/linux" -I third_party/tinyasr/include \
  -o native/libtinyasr_jni-host.so native/tinyasr_jni/tinyasr_jni.c \
  third_party/tinyasr/target/release/libtinyasr.a -lm -lpthread -ldl
# models dir must contain tinyasr/{en-fa.tzf,silero_vad.onnx,tinylid.bin}
gradle testDebugUnitTest -Dtinyasr.lib="$PWD/native/libtinyasr_jni-host.so" -Dtinyasr.models.dir=/path/to/models
```

### Project layout

```
app/src/main/java/com/formom/app/
  MainActivity.kt            setup, permissions, model download, benchmark, voice test
  CaptureConsentActivity.kt  Android capture consent, starts DubbingService
  FileDubbingActivity.kt     file picker, decode, prepare, synced playback
  service/DubbingService.kt  foreground service, MediaProjection lifecycle, overlay + pipeline
  overlay/OverlayController.kt  draggable start/stop bubble, partial + final subtitle window
  audio/PlaybackCapture.kt   AudioPlaybackCapture AudioRecord, 16 kHz mono output, silence detection
  audio/AudioPlayer.kt       AudioTrack playback, allowed-capture = none (no feedback)
  audio/AudioFileDecoder.kt  MediaExtractor + MediaCodec → 16 kHz mono
  audio/StreamingResampler.kt, WavUtils.kt
  pipeline/Engines.kt, DubProcessor.kt, SessionPipeline.kt
  asr/TinyAsrNative.kt       JNI declarations
  asr/TinyAsr.kt             TinyASR wrapper: models, streaming session, file transcription, tinylid
  asr/TinyAsrStreamer.kt     live streaming: rolling probe + tinylid + session + partials
  mt/MarianTokenizer.kt      SentencePiece-BPE tokenizer in Kotlin
  mt/MarianTranslator.kt     ONNX Runtime greedy decoder with KV cache
  tts/PersianTts.kt          sherpa-onnx OfflineTts wrapper (Piper Persian voice)
  vad/SpeechSegmenter.kt     Silero VAD wrapper (file mode)
  models/ModelCatalog.kt, ModelManager.kt  URLs, sizes, SHA-256, download/verify/gunzip
  bench/Benchmark.kt         on-phone benchmark (English + Persian clips)
native/tinyasr_jni/tinyasr_jni.c  JNI bridge to tinyasr.h / tinylid.h (built per ABI in CI)
app/src/test/java/...        unit tests + host native TinyASR integration tests
app/src/main/assets/benchmark_fa.wav  Persian benchmark clip generated in CI (FLEURS, CC BY 4.0)
```
