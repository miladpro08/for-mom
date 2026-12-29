# For Mom v1.1.0 — TinyASR test report

Date: 2026-12-29
Engine: TinyASR pinned commit `ded454fb883c967cbb970a866170ada4b7f85fc9`
Model: `en-fa.tzf` (INT4, English + Persian), `tinylid.bin`, TinyASR `silero_vad.onnx`, `tinypar.tpar`

## What was tested and where

Tests ran in the Linux build sandbox (x86_64, 2 CPU threads, 3.8 GB RAM) through
`libtinyasr_jni-host.so` built from the same TinyASR source and the same JNI bridge
(`native/tinyasr_jni/tinyasr_jni.c`) and the same Kotlin classes that the APK uses.
The Android libraries (`arm64-v8a`, `armeabi-v7a`) are built in CI from the same source.
**The APK was not installed or run on a phone** (no Android device or emulator is available
in this environment). Live internal-audio capture from other apps, the overlay, permission
dialogs, audio output and phone CPU/RAM/battery numbers were not measured on a device.

## Automated test results (host, real models, real speech)

Gradle `testDebugUnitTest` with `-Dtinyasr.lib=... -Dtinyasr.models.dir=...`:
26 tests ran, 26 passed, 0 failed, 0 skipped. Native TinyASR integration tests:

| Test | Input | Result |
|---|---|---|
| `loadsEnglishAndPersianModel` | model files | languages `en`, `fa` loaded; TinyASR library version 10 |
| `recognizesEnglishSpeechOffline` | 6.62 s English clip (LibriSpeech) | lang `en`, "After early nightfall, the yellow lamps would light up here and there the squalid quarter of the Brothels.", 0.34–0.42 s |
| `recognizesPersianSpeechOffline` | 9.54 s Persian FLEURS clip | lang `fa`, "بزرگترین مسابقه سال در ماه دسامبر در زمینهای چوگان لاس کانیگاس اتفاق میافتد." (reference: "...«لاس کانیتاس»..."), 0.36–0.37 s |
| `streamerProducesPartialsAndFinalUtterance` | Persian clip fed in 100 ms chunks | 18 partial updates, 1 final Persian utterance, correct text |
| `mixedLanguageAudioSwitchesLanguagePerUtterance` | English clip + gap + Persian clip | two utterances: `en` then `fa`, both with correct text |
| `recognizesPersianWithBackgroundNoise` | Persian clip + Gaussian noise (~−26 dB below speech RMS) | lang `fa`, all three key words present |
| `longAudioIsTranscribedCompletely` | 3 × Persian clip + gaps (29 s) | 3 of 3 key phrases found, 0.65 s |
| `interruptionAndRecoveryKeepsEngineUsable` | live session pushed half a clip then dropped; new session + file pass | recovery works; English text recognized both in streaming and file mode |
| `developmentConfigIsEmptyAudioIgnored` | 1–2 s digital silence | no language, no text, no utterance emitted |

Other unit tests (unchanged logic plus updated model catalog):
- Model catalog paths, sizes, HTTPS URLs, pinned commit, SHA-256 format.
- ASR noise/hallucination filter, Persian TTS text cleanup/chunking, streaming resampler,
  Marian BPE tokenizer, streaming resampler parity.

## Not tested in this environment (requires a physical Android phone)

- Install of the signed release APK and first-run flow.
- TinyASR `arm64-v8a` / `armeabi-v7a` runtime speed and correctness on device (the libraries are
  cross-compiled in CI; the C code is the same as the host build).
- Playback capture from other apps, MediaProjection consent, overlay subtitles, foreground service.
- Streaming partial text on the overlay.
- Translation (Marian) and Persian Piper TTS on device — unchanged from v1.0.1, but the sandbox
  cannot load the Android-only TTS runtime. `DubProcessor` compiles and its text logic is unit tested.
- Download flow on the phone (the downloader, SHA-256 check, gzip unpack and resume logic are the
  same code path as v1.0.1 plus new checksum/gzip steps; no on-device download was run).
- Phone startup time, first-transcription latency, CPU, RAM and battery use.

## Performance comparison (same x86_64 sandbox, 2 threads, not a phone)

| | For Mom 1.0.1 (Whisper tiny int8) | For Mom 1.1.0 (TinyASR en-fa INT4) |
|---|---|---|
| Model download | ~251–264 MB | ~184 MB |
| English ASR, 6.62 s clip | 0.62 s (single run reported in 1.0.1 README) | 0.22 s (C harness, warm) / 0.34–0.42 s (JVM test incl. first call) |
| Persian ASR | not applicable (Whisper tiny transcribed Persian but "Persian support" was not verified on phone) | 0.36–0.37 s for 9.54 s (file), 0.65 s for 29 s |
| Streaming | none (segment-only) | live partials every few hundred ms; utterance commit ~1.0–1.5 s after speech ends |
| Model size in RAM | Whisper encoder + decoder + tokens (~104 MB files, >~200 MB RSS with runtime) | TinyASR model 34.6 MB + tinylid 4.4 MB + VAD 2.2 MB; measured peak RSS of the C test harness (models + tinylid + 9.5 s transcription): 93 MB (not a phone; Whisper RSS was not re-measured) |
| Translation pivot for other languages | Whisper translate pass | removed (English and Persian only) |

The 1.0.1 numbers came from a different build of the same sandbox class, not a controlled
side-by-side benchmark; treat them as approximate.

## Known limitations

- Only English and Persian source speech is supported now. Other languages are ignored.
- Persian number/name spelling can vary slightly (observed "کانیگاس" vs reference "کانیتاس").
- Live utterance end uses TinyASR end-of-turn events, relative silence (1 s), and a 15 s cap.
  The on-phone benchmark should be run to check real-time behaviour on the target phone.

## CI build and published APK (GitHub Actions run 52552922425)

The workflow `.github/workflows/android.yml` ran on commit `5acc32bf3ee4626d4c521c878bfd689067cdce99`
and every step passed:

- TinyASR built from the pinned upstream commit for the host (x86_64) and for Android
  `arm64-v8a` and `armeabi-v7a` (NDK 27.0.12077973, NEON enabled for 32-bit ARM).
- Unit tests passed in CI with the freshly built host library, real TinyASR models and
  real English + Persian speech clips (the same 26 tests listed above).
- Release APK built, verified and published as GitHub Release `v1.1.0`.

Published file: `for-mom-1.1.0.apk`

- Size: 114,650,316 bytes (about 109 MiB)
- SHA-256: `80870f43dd0f8787f0de0cb47139c12dbd1788d02b2b8ed772879e80f089fb0b`
- Download: https://github.com/miladpro08/for-mom/releases/download/v1.1.0/for-mom-1.1.0.apk
- Package `com.formom.app`, versionCode 4, versionName 1.1.0, minSdk 29
- Native code: `arm64-v8a`, `armeabi-v7a`; both contain `libtinyasr_jni.so`
  (1,945,648 and 1,409,032 bytes)
- `apksigner verify`: signed (APK Signature Scheme v2), 1 signer (debug key)
- ZIP integrity check passes (585 entries); no file name contains "whisper"

The APK was downloaded again from the public release URL and checked with `aapt`,
`apksigner`, `unzip` and Python `zipfile` before writing this section.
Still not done: installing and running this APK on a physical Android phone.
