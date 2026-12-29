# For Mom v1.1.1 — Bundled TinyASR model test report

Date: 2026-12-29
Engine: TinyASR pinned commit `ded454fb883c967cbb970a866170ada4b7f85fc9`
Bundled speech models: `en-fa.tzf` (INT4, English + Persian), `tinylid.bin`, TinyASR `silero_vad.onnx`, `tinypar.tpar`
Other bundled models: Silero VAD (`vad/silero_vad.onnx`), Piper Persian voice (`vits-piper-fa_IR-gyro-medium-int8.tar.bz2`), Marian English→Persian int8 ONNX (5 files)

## What changed in 1.1.1

- All AI model files are packaged inside the APK under `assets/models/` (about 175 MiB of assets
  before APK compression, 204,687,476 bytes after unpacking). The model files appear once in the
  APK, not once per CPU architecture; native libraries stay ABI-specific.
- The runtime model downloader was removed: no HTTP code, no retries, no restart loops, no
  `.part` files, no download screen, no download progress bar, and no `INTERNET` permission in the
  manifest. The old download folder and old Whisper/partial-download leftovers are deleted on
  first launch.
- First launch verifies that every bundled asset exists, checks its SHA-256, extracts it through
  temporary files into a staging folder, verifies the extracted files (size and SHA-256), writes
  the readiness marker, and only then swaps the staging folder into `filesDir/models`. Later
  launches reuse the verified local copy. On failure the app shows the reason and a
  **Retry model setup** button; retry is purely local.
- TinyASR JNI integration, English/Persian recognition, mixed-language streaming, Silero VAD,
  Marian translation, Piper Persian TTS, live dubbing, file dubbing, partial + final transcription
  and audio capture are unchanged. TinyASR is still the only speech-recognition engine.

## What was tested and where

Tests ran in the Linux build sandbox (x86_64, 2 CPU threads, about 3 GB RAM) through
`libtinyasr_jni-host.so` built from the same TinyASR source and the same JNI bridge
(`native/tinyasr_jni/tinyasr_jni.c`) and the same Kotlin classes that the APK uses.
The Android libraries (`arm64-v8a`, `armeabi-v7a`) are built in CI from the same source.
**The APK was not installed or run on a phone or emulator** (no Android device or emulator is
available in this environment). See "Not tested on a device" below.

## Automated tests (host, real bundled models, real speech)

Gradle `testDebugUnitTest` with `-Dtinyasr.lib=... -Dtinyasr.models.dir=<models unpacked from the bundled assets> -Dbundled.models.dir=app/src/main/assets/models`:

**35 tests total: 34 passed, 0 failed, 1 skipped.** The one skipped test is the optional Marian
SentencePiece reference-tokenizer comparison, which needs `-Dmarian.dir` (set only when the
translation model is provided for that check); it is unrelated to model packaging.

### Bundled model packaging and offline first launch (new in 1.1.1)

`BundledModelsInstallerTest` uses the real files from `app/src/main/assets/models` (the exact
files packaged into the APK) and installs an inactive `SecurityManager` (`OfflineGuard`) that
throws `SecurityException` for every remote socket and DNS lookup. The whole test JVM runs with
remote network access blocked.

| Test | Result |
|---|---|
| `firstLaunchUnpacksAndVerifiesAllBundledModels` | Clean/empty install dir: every bundled asset exists, SHA-256 of each asset is checked, all files unpack to a staging folder, the extracted TinyASR files (4), Silero VAD, Marian translation files (5), Persian voice model + tokens are re-hashed and match the pinned SHA-256, extracted size is exactly 204,687,476 bytes, marker written, staging/old folders removed, readiness check true. |
| `laterLaunchReusesVerifiedLocalCopyWithoutReadingAssets` | Second "launch" with an asset source that refuses to open anything: `isPrepared()` true, `prepare()` returns `reused = true`, model file and marker timestamps unchanged, no extraction step runs. Deleting a local model file makes `isPrepared()` false. |
| `markerForDifferentCatalogIsNotTrusted` | A marker with a different catalog fingerprint is rejected, so changed bundled models would be unpacked again. |
| `corruptedBundledAssetFailsCleanlyAndLocalRetryRecovers` | One flipped byte in the bundled `vad/silero_vad.onnx` makes setup fail with a message that names the file and says "checksum mismatch"; no marker is written, the staging folder is removed, nothing is downloaded. A second local attempt with the intact bundled file succeeds and the extracted file matches its SHA-256. |
| `missingBundledAssetGivesMeaningfulError` | Missing `models/tinyasr/en-fa.tzf` gives a clear "missing from this app build / reinstall" error; no marker and no staging folder. |

`OfflineGuaranteeTest` (4 tests):

| Test | Result |
|---|---|
| `androidManifestDoesNotRequestInternet` | `AndroidManifest.xml` has no `android.permission.INTERNET`; `RECORD_AUDIO` is still present. |
| `mainSourcesContainNoNetworkOrDownloadCode` | No main Kotlin source contains `HttpURLConnection`, `openConnection`, `java.net.URL`, `java.net.Socket`, `DownloadManager`, `okhttp`, `http://`, `https://`, `downloadAny` or `downloadGzVerified`. |
| `catalogContainsNoRemoteModelUrls` | The model catalog and model manager sources contain no URLs and no download code. |
| `remoteNetworkAccessIsBlockedInTests` | Under the installed guard, a remote TCP connect and a DNS lookup for `github.com` both throw `SecurityException`. |

`ModelCatalogTest` (6 tests): bundled asset list has no duplicates, all 11 assets are under
`assets/models/` and each has a 64-hex SHA-256 and a pinned size; the four TinyASR files are
`en-fa.tzf`, `silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`; folder-readiness checks for
TinyASR/TTS/Persian voice; bundled asset and extracted size totals; fingerprint is a stable
SHA-256 and the TinyASR commit is pinned.

### TinyASR recognition with the bundled model files (real speech)

`TinyAsrIntegrationTest` (9 tests, none skipped) ran with `tinyasr/{en-fa.tzf, silero_vad.onnx,
tinylid.bin, tinypar.tpar}` copied from the bundled APK assets:

| Test | Input | Result |
|---|---|---|
| `loadsEnglishAndPersianModel` | bundled model files | languages `en`, `fa` loaded |
| `recognizesEnglishSpeechOffline` | 6.62 s English clip (LibriSpeech) | lang `en`, "After early nightfall, the yellow lamps would light up here and there the squalid quarter of the Brothels.", 324 ms |
| `recognizesPersianSpeechOffline` | 9.54 s Persian FLEURS clip | lang `fa`, "بزرگترین مسابقه سال در ماه دسامبر در زمینهای چوگان لاس کانیگاس اتفاق میافتد.", 368 ms |
| `streamerProducesPartialsAndFinalUtterance` | Persian clip fed in 100 ms chunks | 18 partial updates, 1 final Persian utterance, correct text |
| `mixedLanguageAudioSwitchesLanguagePerUtterance` | English clip + silence gap + Persian clip | two utterances: `en` then `fa`, both with correct text |
| `recognizesPersianWithBackgroundNoise` | Persian clip + Gaussian noise (~−26 dB below speech RMS) | lang `fa`, key words present |
| `longAudioIsTranscribedCompletely` | 3 × Persian clip + gaps (29 s) | 3 of 3 key phrases found, 672 ms |
| `interruptionAndRecoveryKeepsEngineUsable` | live session pushed half a clip then dropped; new streaming session + file pass | recovery works; English text recognized both in streaming and file mode |
| `developmentConfigIsEmptyAudioIgnored` | 1–2 s digital silence | no language, no text, no utterance emitted |

Other unit tests (unchanged logic): streaming resampler (4), Marian tokenizer (2, 1 skipped as
noted), DubProcessor noise/hallucination filter (2), Persian TTS text cleanup/chunking (3).

### APK packaging check (local debug build)

A local `assembleDebug` was used only to confirm Android packaging of the assets. Running
`scripts/verify_apk.py` on that debug APK confirmed that all 11 bundled model assets are in the APK
with the expected sizes and SHA-256 (uncompressed content), metadata `com.formom.app`
versionCode 5 / versionName 1.1.1 / minSdk 29, `native-code: arm64-v8a, armeabi-v7a`, and no
`android.permission.INTERNET`. That local debug APK has no ARM TinyASR library and is **not** the
release APK; the signed release APK is built in CI, where `libtinyasr_jni.so` is cross-compiled
for both ABIs and `verify_apk.py` must pass before publishing.

## Not tested on a device (requires a physical Android phone)

- Install of the signed release APK, the first-launch setup on Android (real `AssetManager`
  reading compressed assets, real app storage, real free-space check) and the **Retry model
  setup** button on a device. The installer logic was tested on the host with the same files and
  code, with network access blocked, but this is not an on-device test.
- On-device confirmation that the app opens and starts Persian live dubbing with networking
  disabled. The app has no `INTERNET` permission and no network code, and the model assets are
  inside the APK, but no device or emulator was available to perform a real clean installation.
- TinyASR `arm64-v8a` / `armeabi-v7a` runtime speed and correctness on device (libraries are
  cross-compiled in CI; the C code is the same as the host build).
- Playback capture from other apps, MediaProjection consent, overlay subtitles, foreground service,
  streaming partial text on the overlay.
- Marian translation and Persian Piper TTS on device — unchanged from v1.1.0, but the sandbox
  cannot load the Android-only ONNX/TTS runtimes.
- Phone startup time, first-launch unpack time, first-transcription latency, CPU, RAM and battery.

## Known limitations

- Only English and Persian source speech is supported. Other languages are ignored.
- Persian number/name spelling can vary slightly (observed "کانیگاس" vs reference "کانیتاس").
- Live utterance end uses TinyASR end-of-turn events, relative silence (1 s), and a 15 s cap.
- The APK is larger than v1.1.0 because every AI model is now inside it (see the published APK
  section below); the models are stored once per APK and the native libraries once per ABI.
- Builds stage the model files from the pinned upstream sources listed in the workflow and verify
  every file by SHA-256 before packaging; the APK itself has no runtime dependency on any server.

## CI build and published APK

Workflow: `.github/workflows/android.yml` ("Build For Mom APK"), run
[52578866817](https://github.com/miladpro08/for-mom/actions/runs/52578866817), commit
`8ee46c1355a69cd3273c7f6f5560c48847210c25`. All workflow steps succeeded: model staging with
SHA-256 checks, host TinyASR build, unit tests, ARM64 + ARM32 TinyASR builds, release APK build,
APK verification, artifact upload and release publication.

- **CI unit tests:** `testDebugUnitTest` ran with the CI-built host `libtinyasr_jni-host.so`, the
  TinyASR model files copied from the staged bundled assets, and the full asset directory:
  BUILD SUCCESSFUL. The CI log does not print per-test counts; the identical suite run locally
  gave 34 passed, 0 failed, 1 skipped (see above).
- **Android native libraries built in CI:** `libtinyasr_jni.so` arm64-v8a 1,945,648 bytes,
  armeabi-v7a 1,409,032 bytes. The APK contains only these two ABIs.
- **Release:** [For Mom v1.1.1](https://github.com/miladpro08/for-mom/releases/tag/v1.1.1)
  published 2026-12-29; asset `for-mom-1.1.1.apk`.
- **APK size:** 257,497,734 bytes (245.6 MiB), 596 ZIP entries. Up from 114,650,316 bytes in
  v1.1.0 because all AI models are now inside the APK.
- **APK SHA-256:** `f5efef84b5cdf5b4cfb5715f1d732f3c2bd8cb1d5af08642df5dd08b125f643a`
  (matches the GitHub release asset digest).

Verification performed on the downloaded release APK (both by `scripts/verify_apk.py` in CI and
again locally on the downloaded file):

- **ZIP integrity:** archive opens and lists cleanly (596 entries).
- **Signature:** `apksigner verify` passes, APK Signature Scheme v2, 1 signer, certificate
  `CN=Android Debug, O=Android, C=US` (SHA-256
  `8dc3e13f49c6f7d55814e88cf34ff27693a22072a2ce015f9f711530749d11c1`); same personal-use debug
  key as earlier releases.
- **Version metadata:** `com.formom.app`, versionCode `5`, versionName `1.1.1`, minSdk 29,
  targetSdk 34, label `For Mom`.
- **Permissions:** RECORD_AUDIO, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PROJECTION,
  POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW, WAKE_LOCK, and the AndroidX
  `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. **No `android.permission.INTERNET`.**
- **Native libraries:** `native-code: 'arm64-v8a' 'armeabi-v7a'`; both ABIs contain
  `libtinyasr_jni.so`, `libonnxruntime.so`, `libonnxruntime4j_jni.so`, `libonnxsherpaX.so`,
  `libsherpa-onnx-c-api.so`, `libsherpa-onnx-cxx-api.so`, `libsherpa-onnx-jni.so`. No x86 libs.
- **Bundled model assets (once, not per ABI; 189,347,237 bytes total):** all 11 files are present
  with the expected size and SHA-256:
  `assets/models/tinyasr/{en-fa.tzf, silero_vad.onnx, tinylid.bin, tinypar.tpar}`,
  `assets/models/vad/silero_vad.onnx`, `assets/models/tts/vits-piper-fa.tar.bz2` (stored
  compressed), and `assets/models/mt/{encoder_model_quantized.onnx,
  decoder_model_quantized.onnx, decoder_with_past_model_quantized.onnx, tokenizer_source.json,
  tokenizer_target.json}`.
- **No Whisper or other ASR files** are present in the APK.

**Not verified:** no phone or emulator was available, so the signed release APK was not installed
and the first-launch setup, offline clean install and Persian live dubbing on a device were not
executed. Those checks remain open; see "Not tested on a device" above.
