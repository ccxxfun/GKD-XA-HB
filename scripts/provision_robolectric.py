"""Provision pinned Robolectric Android framework jars in a workspace cache."""

from __future__ import annotations

import hashlib
from pathlib import Path
import sys
from urllib.request import urlopen


VERSIONS = sys.argv[2:] or ["15-robolectric-14663667-2-i7", "17-robolectric-16653203-i7"]
DIR = Path(sys.argv[1]).resolve()


def fetch(url: str) -> bytes:
    with urlopen(url, timeout=120) as response:
        return response.read()


for VERSION in VERSIONS:
    ARTIFACT = f"android-all-instrumented-{VERSION}.jar"
    ROOT = f"https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/{VERSION}/"
    JAR = DIR / ARTIFACT
    SUMS = JAR.with_suffix(".jar.sha1")
    if not JAR.is_file() or not SUMS.is_file():
        print("Fetching checksum for", ARTIFACT, flush=True)
        expected = fetch(ROOT + ARTIFACT + ".sha1").decode("ascii").strip().split()[0]
        if JAR.is_file():
            actual = hashlib.sha1(JAR.read_bytes()).hexdigest()
            if actual == expected:
                SUMS.write_text(expected + "\n", encoding="ascii")
                print("Existing jar SHA-1 verified", flush=True)
                continue
            JAR.unlink()
        temporary = JAR.with_suffix(".jar.part")
        temporary.unlink(missing_ok=True)
        digest = hashlib.sha1()
        total = 0
        with urlopen(ROOT + ARTIFACT, timeout=120) as response, temporary.open("wb") as output:
            content_length = int(response.headers.get("Content-Length", 0))
            while chunk := response.read(1024 * 1024):
                output.write(chunk)
                digest.update(chunk)
                total += len(chunk)
                if total % (8 * 1024 * 1024) < 1024 * 1024:
                    print(f"{ARTIFACT}: {total * 100 // max(content_length, 1)}%", flush=True)
        if digest.hexdigest() != expected:
            temporary.unlink(missing_ok=True)
            raise RuntimeError(f"Robolectric runtime SHA-1 mismatch: {digest.hexdigest()} != {expected}")
        temporary.replace(JAR)
        SUMS.write_text(expected + "\n", encoding="ascii")
    print(f"Robolectric {VERSION} runtime ready: {JAR} ({JAR.stat().st_size:,} bytes)", flush=True)
