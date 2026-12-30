#!/usr/bin/env python3
"""Verify a built For Mom APK.

Checks:
  * ZIP integrity and duplicate entries
  * every bundled AI model asset is present exactly once, with the expected size and SHA-256
  * no obsolete Whisper file and no ".part" download file is packaged
  * both ARM ABIs contain libtinyasr_jni.so
  * optional (with --aapt): package name, versionCode, versionName, minSdk, native ABIs,
    and permissions (INTERNET is required for YouTube link mode; RECORD_AUDIO for capture)
"""

import argparse
import hashlib
import os
import subprocess
import sys
import zipfile

MODEL_ASSETS = {
    "assets/models/tinyasr/en-fa.tzf": (34619127, "35464d05b0f542c898a1194fb7d5abcb99f2743760abcf4dc48934e08a0583c8"),
    "assets/models/tinyasr/silero_vad.onnx": (2204103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"),
    "assets/models/tinyasr/tinylid.bin": (4443098, "fd4535843d26625a3267b5ca269e145007c62188da718672930bb409653e64bc"),
    "assets/models/tinyasr/tinypar.tpar": (809036, "0a1d94dd4580a67ba3a38946ff66681e2640bf02e411604410a12b6103896ac9"),
    "assets/models/vad/silero_vad.onnx": (643854, "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"),
    "assets/models/tts/matcha-fa_en-khadijah.tar.bz2": (80064875, "2a11571f0f4f3211567a1487b4c0cccf9bfb820528671797549c9ae8e758cd4d"),
    "assets/models/mt/encoder_model_quantized.onnx": (35626929, "62bc743a3db5b6d0e08e8ae3ad656ad6fa27b3937edec93fd0f723d1dd2681be"),
    "assets/models/mt/decoder_model_quantized.onnx": (42330508, "ad147b8729fcd3bcc144d4c2bea7f73bb71ac406eedc593a978aa40fa9e05fd8"),
    "assets/models/mt/decoder_with_past_model_quantized.onnx": (39118564, "c6737d83d924b6e808d0129976666e891a4ae6ccbd8473c59a592de404054363"),
    "assets/models/mt/tokenizer_source.json": (4293790, "962190a69b7436df45b2a3eed0d78eec868a6e0e3e827ff3f4c93fc428730357"),
    "assets/models/mt/tokenizer_target.json": (4293790, "962190a69b7436df45b2a3eed0d78eec868a6e0e3e827ff3f4c93fc428730357"),
}

REQUIRED_LIBS = [
    "lib/arm64-v8a/libtinyasr_jni.so",
    "lib/armeabi-v7a/libtinyasr_jni.so",
    "lib/arm64-v8a/libsherpa-onnx-jni.so",
    "lib/armeabi-v7a/libsherpa-onnx-jni.so",
    "lib/arm64-v8a/libonnxruntime.so",
    "lib/armeabi-v7a/libonnxruntime.so",
    "lib/arm64-v8a/libonnxsherpaX.so",
    "lib/armeabi-v7a/libonnxsherpaX.so",
]

REQUIRED_BENCHMARK = [
    "assets/benchmark_en.wav",
    "assets/benchmark_fa.wav",
]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--aapt", default=os.environ.get("AAPT", ""))
    ap.add_argument("--expected-version-code", default="6")
    ap.add_argument("--expected-version-name", default="1.2.0")
    args = ap.parse_args()

    errors = []
    apk = args.apk
    print(f"APK: {apk}")
    print(f"Size: {os.path.getsize(apk):,} bytes ({os.path.getsize(apk) / 1024 / 1024:.1f} MiB)")

    with open(apk, "rb") as f:
        print("SHA-256:", hashlib.sha256(f.read()).hexdigest())

    with zipfile.ZipFile(apk) as z:
        bad = z.testzip()
        if bad is not None:
            errors.append(f"ZIP integrity check failed at {bad}")
        names = z.namelist()
        print(f"ZIP entries: {len(names)}")
        dups = sorted({n for n in names if names.count(n) > 1})
        if dups:
            errors.append(f"duplicate ZIP entries: {dups[:5]}")

        # Model assets: present once, exact size and SHA-256 of the content.
        for path, (size, sha) in MODEL_ASSETS.items():
            matches = [n for n in names if n == path]
            if len(matches) != 1:
                errors.append(f"model asset {path} found {len(matches)} times")
                continue
            info = z.getinfo(path)
            if info.file_size != size:
                errors.append(f"{path}: size {info.file_size} != {size}")
            h = hashlib.sha256()
            with z.open(path) as stream:
                while True:
                    chunk = stream.read(1024 * 1024)
                    if not chunk:
                        break
                    h.update(chunk)
            digest = h.hexdigest()
            if digest != sha:
                errors.append(f"{path}: SHA-256 {digest} != {sha}")
            print(f"  ok {path} ({size:,} bytes, sha256 {digest[:16]}..., stored {info.compress_type})")

        # No extra model assets that are not pinned, no Whisper, no download leftovers.
        model_entries = [n for n in names if n.startswith("assets/models/")]
        extra = sorted(set(model_entries) - set(MODEL_ASSETS))
        if extra:
            errors.append(f"unexpected model assets in APK: {extra}")
        whisper = [n for n in names if "whisper" in n.lower()]
        if whisper:
            errors.append(f"Whisper files in APK: {whisper[:5]}")
        parts = [n for n in names if n.endswith(".part") or n.endswith(".tmp")]
        if parts:
            errors.append(f"temporary/download files in APK: {parts[:5]}")

        for lib in REQUIRED_LIBS:
            if lib not in names:
                errors.append(f"missing native library {lib}")
            elif not z.getinfo(lib).file_size > 10000:
                errors.append(f"native library {lib} is unexpectedly small")

        for b in REQUIRED_BENCHMARK:
            if b not in names:
                errors.append(f"missing benchmark clip {b}")

    if args.aapt:
        out = subprocess.run([args.aapt, "dump", "badging", apk], capture_output=True, text=True, check=False)
        if out.returncode != 0:
            errors.append(f"aapt dump badging failed: {out.stderr[:300]}")
        else:
            text = out.stdout
            print("aapt:")
            for line in text.splitlines():
                if line.startswith("package:") or line.startswith("sdkVersion:") or line.startswith("native-code:") or line.startswith("uses-permission:") or line.startswith("application-label:"):
                    print(" ", line)
            want_pkg = f"name='com.formom.app' versionCode='{args.expected_version_code}' versionName='{args.expected_version_name}'"
            if want_pkg not in text:
                errors.append(f"package/version mismatch (expected {want_pkg})")
            if "sdkVersion:'29'" not in text:
                errors.append("minSdk is not 29")
            if "native-code: 'arm64-v8a' 'armeabi-v7a'" not in text:
                errors.append("native-code list does not match arm64-v8a and armeabi-v7a")
            if "android.permission.INTERNET" not in text:
                errors.append("APK is missing INTERNET (needed for YouTube link translation)")
            if "android.permission.RECORD_AUDIO" not in text:
                errors.append("APK is missing RECORD_AUDIO (needed for playback capture)")

    if errors:
        print("\nAPK VERIFICATION FAILED:")
        for e in errors:
            print(" -", e)
        return 1
    print("\nAPK verification passed: bundled models, native libraries, version metadata and permissions are correct.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
