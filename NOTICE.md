# Notices and third-party components

For Mom combines the following open components and model files. The model files are not stored in
the source repository; the CI workflow stages them from their public release locations (pinned
commits/URLs), verifies every file by SHA-256 and packages them inside the APK under
`assets/models/`. The app itself never downloads models: it verifies and unpacks the bundled files.

| Component | License / terms | Link |
|---|---|---|
| TinyASR (runtime library, C API, INT4 models, tinylid, built-in Silero VAD wrapper) — pinned commit `ded454fb883c967cbb970a866170ada4b7f85fc9` | Apache-2.0 at the pinned commit (upstream changed from GPL-3.0-or-later to Apache-2.0 on 2026-12-29; For Mom includes the license text, attribution and the exact pinned source commit, and the app source is public) | https://github.com/dkaraush/tinyasr |
| TinyASR model `en-fa.tzf` (English + Persian, INT4) | Apache-2.0 (same repository; models trained mainly on YODAS v3, ESPnet, CC BY 3.0) | https://github.com/dkaraush/tinyasr/tree/ded454fb883c967cbb970a866170ada4b7f85fc9/models |
| TinyASR `tinylid.bin` (spoken language ID) and `tinypar.tpar` (paragraph formatting) | Apache-2.0 (same repository) | https://github.com/dkaraush/tinyasr |
| Silero VAD (TinyASR copy `silero_vad.onnx` v5/v6 + sherpa-onnx copy `silero_vad.onnx`) | MIT | https://github.com/snakers4/silero-vad |
| sherpa-onnx v1.13.5 (Silero VAD segmenter and Piper TTS runtime only; Whisper is not used) | Apache-2.0 | https://github.com/k2-fsa/sherpa-onnx |
| ONNX Runtime 1.27.0 (Android) | MIT | https://github.com/microsoft/onnxruntime |
| Piper voice `fa_IR-gyro-medium` (int8) + espeak-ng data | Model card: dataset https://github.com/gyroing ; check the dataset/voice terms before redistribution. Piper is MIT. | https://github.com/rhasspy/piper , https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models |
| eSpeak NG data (inside the Piper voice package) | GPL-3.0 (data/tool) — included only inside the bundled voice archive in the APK, not linked into the app | https://github.com/espeak-ng/espeak-ng |
| `omid1989ahmadi/marian-en-fa` int8 ONNX (encoder, decoder, decoder-with-past, tokenizers) | MIT (model card); trained on OPUS OpenSubtitles | https://huggingface.co/omid1989ahmadi/marian-en-fa |
| Apache Commons Compress 1.26.2 | Apache-2.0 | https://commons.apache.org/proper/commons-compress/ |
| AndroidX Core, AppCompat, Activity, Lifecycle; Kotlin coroutines | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| `benchmark_en.wav` (fetched in CI, not stored in the repository; LibriSpeech `test-clean` sample `0.wav`) | CC BY 4.0 (Panayotov et al., 2015) | https://www.openslr.org/12 |
| `benchmark_fa.wav` (generated in CI from FLEURS `fa_ir` dev sample `10049006222377318397.wav`) | CC BY 4.0 (Conneau et al., 2022) | https://huggingface.co/datasets/google/fleurs |

## TinyASR license notes

TinyASR is licensed under Apache-2.0 at the pinned commit `ded454fb883c967cbb970a866170ada4b7f85fc9`
(commit message: "License update from GPL-v3 to Apache 2.0"). Earlier commits were under
GPL-3.0-or-later with an app-store exception. For Mom distributes no TinyASR binaries in its source
repository; the APK is built from the pinned upstream source by the GitHub Actions workflow, and the
app source is public at https://github.com/miladpro08/for-mom . `libtinyasr_jni.so` links `libtinyasr.a`
built from that pinned commit; no TinyASR code is modified.

## Added in 1.2.0 (preview)

| Component / source | Notes | Link |
|---|---|---|
| YouTube public watch page and caption tracks (`timedtext`, `tlang=fa`) | Used only at the user's request to show subtitles/translation for a link. No download of audio or video, no DRM or access-control bypass. Unofficial interface; subject to YouTube's Terms of Service. | https://www.youtube.com/t/terms |
| Persian voice candidates evaluated, **not bundled** | `fa_IR-magnoliasis-medium` (Piper; dataset license unknown — rejected), `Kamtera/persian-tts-female-vits` (Coqui VITS, OpenRAIL tag — format conversion needed), `mah92/Khadijah-FA_EN-Matcha-TTS-Model` (Matcha TTS, CC0-1.0 — best candidate, needs vocoder and device test), `vits-piper-fa-haaniye_low` (Mimic3, CC0, low quality — unverified). The bundled voice is still `fa_IR-gyro-medium` (male). | See TEST_REPORT.md |

## Removed components (For Mom 1.0.x)

Whisper tiny (`tiny-encoder.int8.onnx`, `tiny-decoder.int8.onnx`, `tiny-tokens.txt`, the Whisper
archive), the Whisper inference wrapper, the Whisper translate-to-English pass and their download
logic were removed in 1.1.0. Existing Whisper files on the phone are deleted on update. In 1.1.1 the
runtime model downloader was removed completely; all models are bundled in the APK.
