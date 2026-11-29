#!/usr/bin/env python3
"""Reject unreviewed runtime inputs and known proprietary SDK artifacts."""
import hashlib
import json
from pathlib import Path
import re
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PINS = ROOT / "scripts/release-dependencies.sha256.json"
NATIVES = {"libc++_shared.so", "libvlc.so", "libvlcjni.so"}
VENDOR = re.compile(rb"com[./]icatch|libicatch|com[./]ismartdv|JWificam", re.I)


def require(condition, reason):
    if not condition:
        raise SystemExit("Release input check: " + reason)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def checked_inputs():
    base = ROOT / "tools/libvlc"
    paths = [base / "classes.jar"]
    paths += sorted((base / "deps").glob("*.jar"))
    paths += sorted(p for p in (base / "res").rglob("*") if p.is_file())
    paths += sorted((base / "jni/arm64-v8a").glob("*.so"))
    paths += sorted(p for p in (ROOT / "assets").rglob("*") if p.is_file())
    return {str(p.relative_to(ROOT)): digest(p) for p in paths}


def check_inputs():
    expected = json.loads(PINS.read_text())
    actual = checked_inputs()
    require(actual == expected,
            "runtime dependency or resource bytes changed; review provenance "
            "and license notices before updating dependency pins")
    for path in (ROOT / "src").rglob("*"):
        if path.is_file():
            require(path.suffix == ".java" and not path.is_symlink(),
                    f"unexpected source file: {path.relative_to(ROOT)}")
    for path in (ROOT / "src").rglob("*.java"):
        # Protocol discussion in comments is permitted. SDK imports are not.
        imports = re.findall(rb"^\s*import\s+([^;]+);", path.read_bytes(), re.M)
        require(not any(VENDOR.search(i) for i in imports),
                f"vendor import in {path.relative_to(ROOT)}")
    print("Release inputs: reviewed dependencies and assets match pins")


def check_apk(path):
    with zipfile.ZipFile(path) as apk:
        names = apk.namelist()
        natives = {n for n in names if n.startswith("lib/") and n.endswith(".so")}
        require(natives == {"lib/arm64-v8a/" + n for n in NATIVES},
                "unexpected native library in APK")
        expected_assets = {"assets/" + str(p.relative_to(ROOT / "assets"))
                           for p in (ROOT / "assets").rglob("*") if p.is_file()}
        require({n for n in names if n.startswith("assets/") and not n.endswith("/")}
                == expected_assets, "unexpected packaged asset")
        for name in names:
            if re.fullmatch(r"classes\d*\.dex", name):
                # Search for actual package/class descriptors; do not reject
                # plain-language descriptions of a camera protocol.
                data = apk.read(name)
                for pattern in (rb"Lcom/icatch/", rb"Lcom/ismartdv/", rb"Lcom/ismart/"):
                    require(pattern not in data, f"vendor class descriptor in {name}")
            require(not name.lower().endswith((".apk", ".aar", ".jar")),
                    f"nested binary archive: {name}")
    print("Release APK: native libraries, assets and vendor class checks passed")


if __name__ == "__main__":
    check_inputs()
    if len(sys.argv) > 1:
        check_apk(Path(sys.argv[1]))
