"""Check the distributable APK against the native build and source notices."""
import argparse
import hashlib
from pathlib import Path
from zipfile import ZipFile, ZIP_STORED

ROOT = Path(__file__).resolve().parents[1]
MODEL = "zenz/zenz-v3.2-small-Q5_K_M.gguf"
MODEL_SHA256 = "29c223d4c23327b80fd13ebb5ab2555057a46317997d5da391584ffbef0db673"
EXPECTED_NOTICES = {
    "FOLD6-NOTICES.txt", "Fold6-LICENSE.txt", "Mozc-LICENSE.txt",
    "Mozc-dictionary-README.txt", "credits_en.html", "DICTIONARY_NOTICES.md",
    "SudachiDict-LEGAL.txt", "CC-BY-SA-4.0.txt", "llama.cpp-MIT.txt", "Apache-2.0.txt",
}


def digest(stream):
    return hashlib.file_digest(stream, "sha256").hexdigest()


def verify(path):
    notices = ROOT / "app/src/main/assets/licenses"
    local_notices = {f"assets/licenses/{p.name}": p for p in notices.iterdir() if p.is_file()}
    missing = EXPECTED_NOTICES - {p.name for p in local_notices.values()}
    if missing:
        raise ValueError(f"Missing license sources: {sorted(missing)}")
    if (notices / "Fold6-LICENSE.txt").read_bytes() != (ROOT / "LICENSE").read_bytes():
        raise ValueError("The packaged app license differs from LICENSE")

    native = ROOT / "build/upstreamAssets"
    expressions = ROOT / "app/src/main/assets/expressions"
    palette = {f"assets/expressions/{name}": expressions / name for name in ("emoji.tsv", "kaomoji.tsv")}
    files = {**local_notices, **palette, "assets/" + MODEL: native / MODEL,
             "assets/mozc/mozc.data": native / "mozc/mozc.data"}
    with ZipFile(path) as apk:
        names = apk.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK entries")
        for name, source in files.items():
            with source.open("rb") as original, apk.open(name) as packed:
                actual = digest(packed)
                if source.stat().st_size == 0 or actual != digest(original):
                    raise ValueError(f"APK differs from prepared input: {name}")
            if name in ("assets/" + MODEL, "assets/mozc/mozc.data"):
                if apk.getinfo(name).compress_type != ZIP_STORED:
                    raise ValueError(f"{name} must support AssetManager.openFd")
                if name == "assets/" + MODEL and actual != MODEL_SHA256:
                    raise ValueError("Unexpected GGUF model")
                print(name, actual)
        expected_assets = {name for name in names if name.startswith("assets/")}
        if expected_assets != set(files):
            raise ValueError(f"Unexpected APK assets: {expected_assets ^ set(files)}")
        libraries = {f"lib/{abi}/lib{library}.so" for abi in ("arm64-v8a", "x86_64")
                     for library in ("mozc", "foldzenz")}
        if libraries != {name for name in names if name.startswith("lib/")}:
            raise ValueError("Unexpected APK native libraries or architectures")
        for name in libraries:
            if apk.getinfo(name).compress_type != ZIP_STORED or apk.getinfo(name).file_size == 0:
                raise ValueError(f"Invalid native library: {name}")
    print(f"{path.name}: model, dictionary, {len(libraries)} libraries and {len(local_notices)} notices verified")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    verify(parser.parse_args().apk)
