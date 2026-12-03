#!/usr/bin/env python3
"""Create/update this version's GitHub Release and upload the verified perf APK."""
from __future__ import annotations
import hashlib
import json
import os
import subprocess
import sys
from pathlib import Path


def run(args: list[str], *, capture: bool = False) -> str:
    result = subprocess.run(args, text=True, check=False, capture_output=capture)
    if result.returncode:
        if capture and result.stderr:
            print(result.stderr, file=sys.stderr)
        raise SystemExit(result.returncode)
    return result.stdout.strip() if capture else ""


def main() -> int:
    if len(sys.argv) != 2:
        raise SystemExit("Usage: publish_perf_apk.py APK")
    apk = Path(sys.argv[1])
    if not apk.is_file():
        raise SystemExit(f"APK not found: {apk}")
    repo = os.environ.get("GITHUB_REPOSITORY", "")
    if not repo:
        raise SystemExit("GITHUB_REPOSITORY is required")
    build = Path("gkd-app/build.gradle.kts").read_text(encoding="utf-8")
    import re
    code = int(re.search(r"versionCode\s*=\s*(\d+)", build)[1])
    name = re.search(r'versionName\s*=\s*"([^"]+)"', build)[1]
    tag = f"v{name}"
    remote_asset = f"GKD-XA-{tag}-perf.apk"
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    release = subprocess.run(
        ["gh", "api", f"repos/{repo}/releases/tags/{tag}"],
        text=True, capture_output=True, check=False,
    )
    if release.returncode != 0:
        release = subprocess.run(
            ["gh", "api", f"repos/{repo}/git/ref/tags/{tag}"],
            text=True, capture_output=True, check=False,
        )
        if release.returncode != 0:
            run(["gh", "api", f"repos/{repo}/git/refs", "-X", "POST",
                 "-f", f"ref=refs/tags/{tag}",
                 "-f", f"sha={os.environ['GITHUB_SHA']}"])
        run(["gh", "release", "create", tag, "--repo", repo,
             "--title", f"GKD-XA {tag} Performance Build",
             "--notes", f"Automated performance test APK, version {name} ({code})."])
    import shutil
    import tempfile
    with tempfile.TemporaryDirectory() as temporary:
        named_apk = Path(temporary) / remote_asset
        shutil.copy2(apk, named_apk)
        run(["gh", "release", "upload", tag, str(named_apk), "--repo", repo, "--clobber"])
    print(f"Uploaded {remote_asset}, sha256={digest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
