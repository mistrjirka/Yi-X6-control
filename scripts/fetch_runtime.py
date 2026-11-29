#!/usr/bin/env python3
"""Download only the reviewed open-source artifacts and verify every build input."""
import hashlib
import io
import json
from pathlib import Path
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PINS = json.loads((ROOT / "scripts/release-dependencies.sha256.json").read_text())
SOURCES = json.loads((ROOT / "scripts/runtime-sources.json").read_text())


def sha(data):
    return hashlib.sha256(data).hexdigest()


def fetch(url, expected=None):
    if not url.startswith("https://"):
        raise ValueError("HTTPS required")
    with urllib.request.urlopen(url, timeout=90) as response:
        data = response.read(150 * 1024 * 1024 + 1)
    if len(data) > 150 * 1024 * 1024:
        raise ValueError("Dependency archive exceeds size limit")
    if expected and sha(data) != expected:
        raise ValueError("Dependency archive checksum mismatch: " + url)
    return data


def write(path, data, expected):
    if sha(data) != expected:
        raise ValueError("Dependency checksum mismatch: " + path)
    dest = ROOT / path
    if dest.exists() and sha(dest.read_bytes()) == expected:
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=dest.parent, delete=False) as temp:
        temp.write(data)
        name = temp.name
    Path(name).replace(dest)


def main():
    vlc = SOURCES["libvlc"]
    archive = fetch(vlc["url"], vlc["sha256"])
    with zipfile.ZipFile(io.BytesIO(archive)) as aar:
        for path, digest in PINS.items():
            prefix = "tools/libvlc/"
            if not path.startswith(prefix) or path.startswith(prefix + "deps/"):
                continue
            write(path, aar.read(path[len(prefix):]), digest)
    for name, url in SOURCES["androidx"].items():
        data = fetch(url)
        if url.endswith(".aar"):
            with zipfile.ZipFile(io.BytesIO(data)) as aar:
                data = aar.read("classes.jar")
        path = "tools/libvlc/deps/" + name
        write(path, data, PINS[path])
    dep = SOURCES["test_json"]
    write("tools/json-20240303.jar", fetch(dep["url"], dep["sha256"]), dep["sha256"])
    print("Reviewed runtime and test dependencies installed")


if __name__ == "__main__":
    main()
