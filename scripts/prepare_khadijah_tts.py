#!/usr/bin/env python3
"""Stage and pin the Sherpa-ONNX Khadijah Persian Matcha TTS package.

The acoustic model and HiFi-GAN vocoder are verified against upstream SHA-256
values. The archive metadata is generated from the exact downloaded package and
injected into ModelCatalog/verify_apk.py before Gradle compiles the app.
"""
from __future__ import annotations
import hashlib
import re
import shutil
import subprocess
import tarfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSET_DIR = ROOT / "app/src/main/assets/models/tts"
WORK = Path("/tmp/for-mom-khadijah")
MODEL_REPO = "https://huggingface.co/csukuangfj/matcha-tts-fa_en-khadijah"
VOCODER_REPO = "https://huggingface.co/csukuangfj/sherpa-onnx-hifigan"
MODEL_SHA = "f787627c08c782fc47b7d3a8131cfa25e58eb3a9de117a39723f36cab9c682bc"
VOCODER_SHA = "a41d404cce7924493540238da5b30a4bc14b6ddaf1a37f3c79fa4f59548c19f0"
ARCHIVE_NAME = "matcha-fa_en-khadijah.tar.bz2"
PREFIX = "matcha-tts-fa_en-khadijah/"

def run(*args: str) -> None:
    subprocess.run(args, check=True)

def sha(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()

def replace_const(source: str, name: str, value: str) -> str:
    pattern = rf'(^\s*const val {re.escape(name)} = ).*$'
    updated, count = re.subn(pattern, lambda m: m.group(1) + value, source, count=1, flags=re.M)
    if count != 1:
        raise RuntimeError(f"Could not update exactly one ModelCatalog constant: {name}")
    return updated

def main() -> None:
    shutil.rmtree(WORK, ignore_errors=True)
    WORK.mkdir(parents=True)
    run("git", "lfs", "install", "--skip-repo")
    model_repo = WORK / "model-repo"
    vocoder_repo = WORK / "vocoder-repo"
    run("git", "clone", "--depth", "1", MODEL_REPO, str(model_repo))
    run("git", "-C", str(model_repo), "lfs", "pull")
    run("git", "clone", "--depth", "1", VOCODER_REPO, str(vocoder_repo))
    run("git", "-C", str(vocoder_repo), "lfs", "pull")

    model = model_repo / "model.onnx"
    tokens = model_repo / "tokens.txt"
    espeak = model_repo / "espeak-ng-data"
    vocoder = vocoder_repo / "hifigan_v2.onnx"
    for p in (model, tokens, vocoder, espeak / "fa_dict"):
        if not p.exists():
            raise RuntimeError(f"Required Khadijah asset is missing: {p}")
    if sha(model) != MODEL_SHA:
        raise RuntimeError("Khadijah model SHA-256 mismatch; upstream model changed")
    if sha(vocoder) != VOCODER_SHA:
        raise RuntimeError("HiFi-GAN vocoder SHA-256 mismatch; upstream model changed")
    if tokens.stat().st_size != 940:
        raise RuntimeError("Unexpected Khadijah tokens.txt size")

    stage = WORK / "matcha-tts-fa_en-khadijah"
    stage.mkdir()
    shutil.copy2(model, stage / "model.onnx")
    shutil.copy2(tokens, stage / "tokens.txt")
    shutil.copy2(vocoder, stage / "hifigan_v2.onnx")
    shutil.copytree(espeak, stage / "espeak-ng-data", symlinks=False)

    archive = ASSET_DIR / ARCHIVE_NAME
    ASSET_DIR.mkdir(parents=True, exist_ok=True)
    with tarfile.open(archive, "w:bz2", compresslevel=9, dereference=True) as tar:
        for p in sorted(stage.rglob("*")):
            rel = p.relative_to(WORK).as_posix()
            info = tar.gettarinfo(str(p), arcname=rel)
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            info.mtime = 0
            if p.is_file():
                with p.open("rb") as f:
                    tar.addfile(info, f)
            else:
                tar.addfile(info)

    files = [p for p in stage.rglob("*") if p.is_file()]
    extracted_bytes = sum(p.stat().st_size for p in files)
    metadata = {
        "TTS_TAR_BYTES": str(archive.stat().st_size) + "L",
        "TTS_ARCHIVE_SHA256": f'"{sha(archive)}"',
        "TTS_MODEL_BYTES": str(model.stat().st_size) + "L",
        "TTS_MODEL_SHA256": f'"{MODEL_SHA}"',
        "TTS_VOCODER_BYTES": str(vocoder.stat().st_size) + "L",
        "TTS_VOCODER_SHA256": f'"{VOCODER_SHA}"',
        "TTS_TOKENS_BYTES": str(tokens.stat().st_size) + "L",
        "TTS_TOKENS_SHA256": f'"{sha(tokens)}"',
        "TTS_EXTRACTED_BYTES": str(extracted_bytes) + "L",
    }
    catalog_path = ROOT / "app/src/main/java/com/formom/app/models/ModelCatalog.kt"
    catalog = catalog_path.read_text(encoding="utf-8")
    for name, value in metadata.items():
        catalog = replace_const(catalog, name, value)
    catalog_path.write_text(catalog, encoding="utf-8")

    verify_path = ROOT / "scripts/verify_apk.py"
    verify = verify_path.read_text(encoding="utf-8")
    lines = verify.splitlines()
    matches = [
        i for i, line in enumerate(lines)
        if line.lstrip().startswith('"assets/models/tts/')
    ]
    if len(matches) != 1:
        raise RuntimeError(
            f"Expected exactly one TTS asset entry in APK verifier; found {len(matches)}"
        )
    lines[matches[0]] = (
        f'    "assets/models/tts/{ARCHIVE_NAME}": '
        f'({archive.stat().st_size}, "{sha(archive)}"),'
    )
    verify_path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Prepared {archive} ({archive.stat().st_size} bytes)")
    print(f"Model SHA-256: {MODEL_SHA}")
    print(f"Vocoder SHA-256: {VOCODER_SHA}")
    print(f"Tokens SHA-256: {sha(tokens)}")
    print(f"Extracted bytes: {extracted_bytes}")

if __name__ == "__main__":
    main()
