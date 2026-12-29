"""Install checksum-verified Google SDK package archives without sdkmanager HTTP."""

from __future__ import annotations

import hashlib
from pathlib import Path
from urllib.request import urlopen
import zipfile


ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / ".local-build-tools"
SDK = TOOLS / "android-sdk"
BASE_URL = "https://dl.google.com/android/repository/"
PACKAGES = (
    ("platform-37.0_r02.zip", "ed8ebf7f8822a4de5686d427f237d2fa30ff7410", SDK / "platforms" / "android-37.0"),
    ("build-tools_r37_windows.zip", "e9c97e26b5b5678002e9d3fed632c841ae62d99f", SDK / "build-tools" / "37.0.0"),
)


def download(name: str, checksum: str) -> Path:
    archive = TOOLS / name
    if not archive.is_file() or hashlib.sha1(archive.read_bytes()).hexdigest() != checksum:
        temp = archive.with_suffix(archive.suffix + ".part")
        temp.unlink(missing_ok=True)
        digest = hashlib.sha1()
        with urlopen(BASE_URL + name, timeout=60) as response, temp.open("wb") as output:
            while chunk := response.read(1024 * 1024):
                output.write(chunk)
                digest.update(chunk)
        if digest.hexdigest() != checksum:
            temp.unlink(missing_ok=True)
            raise RuntimeError(f"SHA-1 mismatch for {name}: {digest.hexdigest()}")
        temp.replace(archive)
    return archive


def extract_package(archive: Path, destination: Path) -> None:
    destination.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(archive) as zipped:
        names = [info.filename for info in zipped.infolist() if not info.is_dir()]
        if not names:
            raise RuntimeError(f"Empty SDK package {archive.name}")
        first = names[0].split("/", 1)
        prefix = first[0] + "/" if len(first) == 2 and all(n.startswith(first[0] + "/") for n in names) else ""
        for info in zipped.infolist():
            if info.is_dir():
                continue
            relative = info.filename[len(prefix):] if prefix else info.filename
            target = destination / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            with zipped.open(info) as source, target.open("wb") as output:
                output.write(source.read())
    if not (destination / "source.properties").is_file():
        raise RuntimeError(f"No source.properties in {destination}")
    print(f"Installed {archive.name} -> {destination}", flush=True)


def main() -> None:
    for name, checksum, destination in PACKAGES:
        archive = download(name, checksum)
        extract_package(archive, destination)


if __name__ == "__main__":
    main()
