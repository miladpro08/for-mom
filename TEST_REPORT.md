# For Mom v1.2.1 — validation status

Branch: feature/youtube-persian-dubbing. This change reduces peak memory during YouTube preparation by closing the Marian translator before loading Persian TTS. The change is intended to avoid holding both large models in memory at once; no device-level memory measurement is claimed.

Version: 1.2.1 / versionCode 7.

Validation status: awaiting the GitHub Actions run for this commit. Physical-device testing on the Xiaomi Mi 9T Pro remains outstanding. The bundled Persian voice remains male; female voice replacement is not included in this build.

---

# For Mom v1.2.0 preview — test report

Date: 2026-12-29. Branch `feature/youtube-persian-dubbing`.
The v1.1.1 report (bundled model tests, CI run 52578866817) is in git history.

**This preview has not been run on a physical phone.** The test device (Xiaomi Mi 9T Pro,
Android 11) was not available in the cloud build environment.

## 1. Existing application (v1.1.1 on `main`)

- Kotlin Android app, `com.formom.app`, minSdk 29, target 34, arm64-v8a + armeabi-v7a.
- Offline pipeline: TinyASR (English + Persian only, Apache-2.0) → Marian en→fa int8 ONNX
  (`omid1989ahmadi/marian-en-fa`, MIT) → Piper `fa_IR-gyro-medium-int8` via sherpa-onnx.
- 11 model files are bundled in the APK and verified by SHA-256 on first launch.
- Mode B = internal-audio dubbing (MediaProjection playback capture → TinyASR live stream →
  overlay subtitle + voice). File mode dubs a picked file. No YouTube link mode, no INTERNET
  permission, no female voice, English/Persian speech only.

## 2. Free engine research

Speech recognition:
- TinyASR covers English and Persian only. No free multilingual on-device model was added:
  sherpa-onnx Whisper small is about 639 MB (too large), Whisper tiny is much less accurate.
  Multilingual speech without captions stays open (whisper.cpp MIT + Whisper small is the next option).

Translation:
- Bundled Marian en→fa is kept for English captions. Lines are split at sentence boundaries
  before translation because the model accepts at most 120 source tokens.
- NLLB-200 distilled 600M is CC-BY-NC and too large for the APK: not used.
- Other caption languages (Arabic, Turkish, German, French, Japanese, Korean, ...) use YouTube's
  Persian caption text (`tlang=fa`). Free, no key, but quality is YouTube's and the interface is
  unofficial.

Persian voice (measured with `piper-tts` and a pitch estimator on the sentence
"سلام مامان. این یک آزمایش صدای فارسی برای برنامه فور مام است. امروز هوا خیلی قشنگ است."):

| Voice | Source / license | Median pitch (F0) | Verdict |
|---|---|---|---|
| `fa_IR-gyro-medium-int8` (bundled now) | Piper, model card: fine-tuned from Persian male dataset | **109 Hz** (p10 73, p90 169) | Male. Must be replaced. |
| `fa_IR-magnoliasis-medium` | Piper; model card says dataset license **Unknown**, no rights granted | **213 Hz** (p10 181, p90 276) | Female pitch, but **rejected: no license**. |
| `Kamtera/persian-tts-female-vits` | Coqui VITS, single female speaker, OpenRAIL tag, PyTorch `.pth` | not synthesized | Not in sherpa-onnx format. |
| `matcha-tts-fa_en-khadijah` | `mah92/Khadijah-FA_EN-Matcha-TTS-Model`, **CC0-1.0**, Persian + English, female, 76.5 MB, in sherpa-onnx tts-models | not synthesized (vocoder file not reachable) | **Best free female candidate**, not bundled yet. |
| `vits-piper-fa-haaniye_low` (Mimic3) | CC0, public-domain dataset, low quality | could not run (sherpa Python wheel had no eSpeak frontend) | Unverified. |

Conclusion: the shipped voice is male. No verified free female Iranian Persian voice is bundled.
Khadijah (CC0, Matcha TTS) is the next step and must be listened to on a phone first.

YouTube access:
- Captions are read from the public watch page (`ytInitialPlayerResponse` → caption tracks →
  WebVTT). No DRM, login or access control is bypassed; no video or audio is downloaded.
- This is not an official YouTube API. It can break if YouTube changes its page and may conflict
  with YouTube's terms of service for automated access.
- Android 11 playback capture (Mode B) works only when the source app allows capture. Whether the
  YouTube app allows it on the Mi 9T Pro is **not verified**.

## 3. What 1.2.0 adds (Mode A)

- Main screen: large YouTube link box + large Persian translate button. The live button is
  renamed "Live translation (YouTube / other app)".
- `youtube/YoutubeLogic.kt`: link parser (watch, youtu.be, shorts, embed, live, music), WebVTT
  parser, track selector (Persian → direct, English → on-phone Marian, other → YouTube Persian
  caption), caption cursor that skips stale lines, Arabic→Persian normalization, translation splitter.
- `youtube/YoutubeCaptions.kt`: HTTPS with timeouts and 3 attempts, plain Persian error messages.
- `youtube/YouTubeLinkActivity.kt`: translates all caption lines before playback starts, then
  plays the embedded YouTube player and speaks each Persian line at its caption time (bounded
  audio queue, at most 2 clips). Speech stops on pause/seek; subtitles update per line; an
  "Open in YouTube" button is offered for live mode.
- Manifest: INTERNET (Mode A only), new activity. Models stay bundled; no downloads.
- Version 1.2.0 / versionCode 6. `CHANGELOG.md` added.

## 4. Checks done

- Local (host JVM, JDK 17, Android SDK 34): `gradle compileDebugKotlin compileDebugUnitTestKotlin`
  BUILD SUCCESSFUL.
- `gradle testDebugUnitTest --tests "com.formom.app.youtube.*" --tests "com.formom.app.OfflineGuaranteeTest"
  --tests "com.formom.app.pipeline.DubProcessorTest" --tests "com.formom.app.tts.PersianTtsTextTest"
  --tests "com.formom.app.models.ModelCatalogTest"`: **26 tests, 0 failed**.
  - `YoutubeLogicTest` (11): link formats, invalid links, WebVTT (tags, entities, hours, duplicate
    lines), music labels, track order, empty results, stale-cue skip and seek, Persian letters and
    digits, long-text splitting.
  - `OfflineGuaranteeTest` (4): INTERNET declared for YouTube mode; network code only under
    `youtube/`; no download code; model catalog has no URLs; remote sockets blocked in tests.
- CI workflow on the feature branch: stages pinned models, runs all host unit tests (including
  bundled-model installer and native TinyASR tests), builds ARM TinyASR, builds the release APK,
  runs `scripts/verify_apk.py` (ZIP integrity, signature, model hashes, ABIs, version 1.2.0/6,
  INTERNET + RECORD_AUDIO permissions) and publishes the pre-release `v1.2.0-preview`.
  Result of the latest run is recorded on GitHub Actions and the release page.

## 5. Not tested (open)

- Install and run of the preview APK on the Mi 9T Pro (Android 11): caption fetch from the real
  YouTube page, embedded player, voice playback, subtitle timing, long videos, poor network,
  reconnection, memory use and delays are **unmeasured on a device**.
- Translation quality for Arabic, Turkish, German, French, Japanese and Korean captions (YouTube's
  Persian caption text; not checked sample by sample).
- Mode B on YouTube: playback capture may deliver silence if YouTube blocks capture.
- Female Persian voice: not solved. The shipped voice is still male.
- Non-English speech without captions (ASR) and female TTS on device.
