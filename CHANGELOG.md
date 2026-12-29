# Changelog

## 1.2.1 (versionCode 7) — YouTube preparation memory optimization

- Caption translation now completes and releases the Marian English→Persian model before the Persian TTS model is loaded. This reduces overlapping model memory use on phones with limited RAM.
- No change to translation output, caption timing, or the bundled voice.
- The bundled Persian voice is still Piper fa_IR-gyro (male). A natural female Iranian Persian voice remains a release blocker; no replacement is claimed in this build.
- Physical-device testing on the Xiaomi Mi 9T Pro is still required.

## 1.2.0 (versionCode 6) — YouTube link translation (preview)

New:
- Mode A: paste a YouTube link on the main screen and tap the large Persian button.
  The app reads the public caption track, makes Persian subtitles and speaks them in
  Persian while the embedded YouTube player runs.
- Captions: Persian captions are used directly. English captions are translated on the
  phone by the bundled Marian en-fa model (sentence-split so long lines stay complete).
  Other caption languages use YouTube's own Persian caption text (free, no API key).
- Plain Persian error messages for bad links, missing captions, offline phone and
  blocked embedding. A button opens the video in the YouTube app for live mode.
- Caption cursor skips lines that are already over, so slow speech does not build a
  growing delay. Translated captions are prepared before playback starts.
- Unit tests for link parsing, WebVTT parsing, track choice, cursor behaviour and
  Persian text normalization.

Changed:
- The app requests the INTERNET permission (only for YouTube link translation).
  All AI models are still inside the APK; nothing is downloaded.
- Main screen has a large YouTube link box and a large translate button. The live
  button is now called "Live translation (YouTube / other app)".
- Version 1.2.0, versionCode 6.

Limitations (not fixed in this version):
- The Persian voice is still the bundled Piper fa_IR-gyro voice. Measured pitch is about
  109 Hz (male). A free female Iranian Persian voice is not bundled yet.
- Live mode (Mode B) is unchanged and still not tested on a physical phone.
- YouTube caption fetching uses the public watch page. It can break if YouTube changes
  its page, and it is not an official API.
