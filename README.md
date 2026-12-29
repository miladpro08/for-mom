# For Mom

Standalone Android app (package `com.formom.app`, Android 10+) with two modes:

- **Mode A — YouTube link translation:** paste a YouTube link, get Persian subtitles and
  spoken Persian. This mode uses the internet to read the public video page and captions.
- **Mode B — Live translation:** dubs speech from other apps (including YouTube) in near
  real time with Android internal playback capture. This mode is offline.

All AI models are built into the APK; nothing is downloaded at runtime. Live mode captures
**internal playback audio**, never the microphone.

**Status of 1.2.0 (preview):** YouTube link mode is new and has passed only host unit tests
and the CI APK build. It has **not been run on a physical phone**. The bundled voice is the
existing Piper `fa_IR-gyro` voice, which measured as a male voice. See [TEST_REPORT.md](TEST_REPORT.md).

- Live dubbing with a floating start/stop button, Persian subtitle overlay and spoken Persian dub
- File-dubbing mode for videos and audio files on the phone
- On-phone benchmark screen (ASR, translation, TTS, end-to-end)
- No root, no PC, no account, no telemetry. INTERNET is used only for YouTube link translation.

**Download APK:** https://github.com/miladpro08/for-mom/releases/latest (stable release is still v1.1.1; the 1.2.0 preview is a pre-release that needs phone testing)

> Status: v1.1.1 bundles **TinyASR and every other AI model inside the APK**. It was compiled and
> tested with real English and Persian audio through the same native library and Kotlin bridge that
> the APK contains, on the build machine (x86_64). It has **not yet been run on a physical phone**.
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

## Mode A — YouTube link translation (new in 1.2.0 preview)

1. Paste a link (watch, youtu.be, shorts, embed or live) in the large box on the main screen.
2. Tap the large Persian button **ترجمهٔ فارسی ویدیوی یوتیوب**.
3. Forge Mom reads the public caption track, makes Persian subtitles and prepares the Persian voice.
4. Tap play in the embedded player. Persian subtitles and the Persian voice follow the video time.
   If the video cannot be embedded, use **باز کردن در برنامهٔ یوتیوب** and live mode.

Caption sources:
- Persian captions: used directly.
- English captions: translated on the phone with the bundled Marian model.
- Other caption languages: YouTube's own Persian caption text (`tlang=fa`) is used. This is free
  and needs no API key, but its quality is YouTube's. It is an unofficial interface.
- Videos without captions, and speech in other languages without captions, are not supported yet.

## Speech recognition: TinyASR only

- Engine: [TinyASR](https://github.com/dkaraush/tinyasr) pinned to commit
  `ded454fb883c967cbb970a866170ada4b7f85fc9`, built from source in CI for `arm64-v8a` and
  `armeabi-v7a` (`libtinyasr_jni.so`, C API from `native/tinyasr_jni/tinyasr_jni.c`).
- Model: `en-fa.tzf` (INT4, one model with **English and Persian**), built into the APK.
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
- YouTube link mode needs the internet and a video with a caption track.
- The bundled Persian voice is male (measured about 109 Hz). A free female voice is not bundled yet.
- The APK is signed with the Android debug key (personal use).

## Install and first run

1. On the phone, open https://github.com/miladpro08/for-mom/releases/latest and download the APK
   (package `com.formom.app`). For the 1.2.0 preview, open the pre-release
   `v1.2.0-preview` instead.
2. Open the file. If Android asks, allow “Install unknown apps” for the browser/file manager.
3. Open **For Mom**. On first launch the app checks the AI models inside the APK, verifies their
   SHA-256, unpacks them into private storage and verifies the extracted files (about 195 MB, needs
   no internet and normally takes a few seconds). Later launches reuse the verified local copy.
   If setup fails, For Mom shows the reason and a **Retry model setup** button; it never downloads
   anything.
4. **Step 2 – Permissions.** Tap *Grant permissions* for live mode:
   - Allow **Notifications** (Android 13+).
   - Allow **Microphone / Audio capture**. Android calls the `RECORD_AUDIO` permission
     “microphone”; For Mom uses it only for internal playback capture and never opens the microphone.
   - Turn on **Display over other apps** for the For Mom app (floating button and subtitles).
5. **Step 3 – Test.** Tap *Test Persian voice* to check the offline Persian voice.

## Live dubbing (Mode B)

1. In For Mom tap **Live translation (YouTube / other app)**.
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

## Bundled models (inside the APK, no downloads)

| Component | Model | Files / size in APK | Source |
|---|---|---|---|
| Speech recognition + built-in Silero VAD | TinyASR `en-fa.tzf` (English + Persian, INT4) | 34.6 MB | `dkaraush/tinyasr` at pinned commit `ded454f` (`models/`) |
| TinyASR Silero VAD | `silero_vad.onnx` (v5/v6) | 2.2 MB | same |
| Language ID | `tinylid.bin` | 4.4 MB | same |
| Paragraph model | `tinypar.tpar` | 0.8 MB | same |
| Voice activity detection (file mode segmenter) | Silero VAD (sherpa-onnx) | 0.64 MB | k2-fsa/sherpa-onnx releases |
| Persian speech synthesis | Piper `fa_IR-gyro-medium` int8 + espeak-ng data | archive 21.0 MB (36.3 MB unpacked, 359 files) | k2-fsa/sherpa-onnx releases (`tts-models`) |
| English → Persian translation | `omid1989ahmadi/marian-en-fa` int8 ONNX (encoder, decoder, decoder-with-past, tokenizers) | 5 files, 125.7 MB | Hugging Face |
| Native libraries in APK | TinyASR (built from source in CI), sherpa-onnx v1.13.5, ONNX Runtime Android 1.27.0 | ABI-specific (`arm64-v8a`, `armeabi-v7a`) | GitHub / JitPack / Maven Central |

All model files are packaged once in `assets/models/` inside the APK (about 189 MB before APK
compression; unpacked size about 205 MB). The repository does not store these large binaries: the
CI workflow stages them from the pinned sources above into `app/src/main/assets/models/`, checks
the SHA-256 of every file, and then builds the APK. The shipped APK is self-contained and does not
download models.

On first launch For Mom checks that each bundled file exists, verifies its SHA-256, copies it to a
staging folder through temporary files, verifies the extracted files (size and SHA-256), writes a
readiness marker and swaps the staging folder into `filesDir/models`. Only after all checks pass is
setup marked complete. Later launches reuse the verified local copy. If the bundled files are missing
or damaged, the app shows a clear error and a retry button; no download is attempted. Obsolete
Whisper files and old download leftovers from 1.0.x/1.1.0 are deleted automatically.
See [NOTICE.md](NOTICE.md) for licenses and attribution.

## Privacy and permissions

For Mom requests `INTERNET` only for YouTube link translation. Model setup, live mode and file mode
need no network connection, and no model is ever downloaded.

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Required by Android for playback capture (`AudioPlaybackCaptureConfiguration`); microphone is never opened |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Keep live dubbing running while another app is in front |
| `POST_NOTIFICATIONS` | Show the ongoing dubbing notification |
| `SYSTEM_ALERT_WINDOW` | Floating start/stop button and subtitle overlay |
| `WAKE_LOCK` (declared, not required in code) | Available for future use |
| `INTERNET` | Read the public YouTube video page and caption track for Mode A only |

- No microphone access, no screen video capture (no `VirtualDisplay`), no analytics, no servers.
- Captured audio is processed in memory and never stored.
- File mode uses the system file picker and only reads the file you select.

## Build from source

Requirements: JDK 17, Gradle 8.7, Android SDK platform 34 + build-tools 34.0.0, Android NDK
27.0.12077973, Rust stable with targets `aarch64-linux-android` and `armv7-linux-androideabi`.

The GitHub Actions workflow (`.github/workflows/android.yml`) does everything:

1. checks out this repository and TinyASR at pinned commit `ded454fb883c967cbb970a866170ada4b7f85fc9`;
2. stages every AI model from the pinned sources into `app/src/main/assets/models/` and checks
   every file against its SHA-256 (the upstream TinyASR `.gz` archives are verified, then
   decompressed to the plain upstream files that are packaged);
3. builds `libtinyasr_jni.so` for the host and runs the unit tests (offline model setup with
   network blocked, real English and Persian TinyASR tests with the bundled model files);
4. builds `libtinyasr_jni.so` for `arm64-v8a` and `armeabi-v7a` into `app/src/main/jniLibs`;
5. builds the release APK, checks the APK with `scripts/verify_apk.py` (ZIP integrity, signature,
   every bundled model asset by SHA-256, native libraries for both ABIs, version metadata, and
   permissions), uploads it and publishes a GitHub Release (or a preview prerelease from the
   `feature/youtube-persian-dubbing` branch).

The bundled asset folder `app/src/main/assets/models/` is generated, not committed; it is listed
in `.gitignore`. A local build without staged assets will fail the model tests by design.

Local unit tests (model setup and offline checks; native TinyASR tests are skipped without the
extra properties):

```bash
gradle testDebugUnitTest -Dbundled.models.dir="$PWD/app/src/main/assets/models"
```

Local native integration tests (optional):

```bash
cargo build --release --manifest-path third_party/tinyasr/Cargo.toml --features c-api
JNI_INC="$(dirname "$(dirname "$(readlink -f "$(which javac)")")")/include"
gcc -shared -fPIC -O2 -I"$JNI_INC" -I"$JNI_INC/linux" -I third_party/tinyasr/include \
  -o native/libtinyasr_jni-host.so native/tinyasr_jni/tinyasr_jni.c \
  third_party/tinyasr/target/release/libtinyasr.a -lm -lpthread -ldl
# models dir must contain tinyasr/{en-fa.tzf,silero_vad.onnx,tinylid.bin,tinypar.tpar}
gradle testDebugUnitTest -Dtinyasr.lib="$PWD/native/libtinyasr_jni-host.so" -Dtinyasr.models.dir=/path/to/models \
  -Dbundled.models.dir="$PWD/app/src/main/assets/models"
python3 scripts/verify_apk.py app/build/outputs/apk/release/app-release.apk --aapt "$ANDROID_HOME/build-tools/34.0.0/aapt"
```

### Project layout

```
app/src/main/java/com/formom/app/
  MainActivity.kt            setup, permissions, local model setup, benchmark, voice test, YouTube link box
  CaptureConsentActivity.kt  Android capture consent, starts DubbingService
  FileDubbingActivity.kt     file picker, decode, prepare, synced playback
  youtube/YouTubeLinkActivity.kt  Mode A: link -> Persian subtitles + Persian voice
  youtube/YoutubeLogic.kt    link parser, WebVTT parser, track selector, caption cursor, text helpers
  youtube/YoutubeCaptions.kt HTTPS caption track reader with retries and plain Persian errors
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
  models/ModelCatalog.kt     bundled asset paths, sizes, SHA-256, extracted layout
  models/BundledModels.kt    offline verify/unpack/atomic publish/reuse of bundled models
  models/ModelManager.kt     Android AssetManager wrapper + obsolete file cleanup (no network)
  bench/Benchmark.kt         on-phone benchmark (English + Persian clips)
native/tinyasr_jni/tinyasr_jni.c  JNI bridge to tinyasr.h / tinylid.h (built per ABI in CI)
app/src/test/java/...        unit tests, offline model setup tests, host native TinyASR integration tests
app/src/main/assets/benchmark_fa.wav  Persian benchmark clip generated in CI (FLEURS, CC BY 4.0)
app/src/main/assets/models/  bundled AI model assets staged and SHA-256 checked in CI (not in git)
scripts/verify_apk.py        APK verification: model assets, hashes, ABIs, version, permissions
```
