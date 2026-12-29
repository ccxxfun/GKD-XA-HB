"""Prepare a checksum-verified JDK 21 and Android SDK 37 in the workspace."""

from __future__ import annotations

import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
from urllib.request import urlopen
import zipfile


ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / ".local-build-tools"
JDK_ARCHIVE = TOOLS / "OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip"
JDK_URL = (
    "https://github.com/adoptium/temurin21-binaries/releases/download/"
    "jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip"
)
JDK_SHA256 = "bbebea1469996b276683c9299c227b294f85c847039c82633218186a4ad4fbf2"
SDK_ARCHIVE = TOOLS / "commandlinetools-win-17093898_latest.zip"
SDK_URL = "https://dl.google.com/android/repository/commandlinetools-win-17093898_latest.zip"
SDK_SHA1 = "967ec3b35648fec8bb5720e2745b04073767a1ce"
# The newest package dispatches sdkmanager to Android CLI, which currently fails
# to create its private bin directory in this locked-down Windows environment.
# Keep a known-compatible Java sdkmanager alongside it for provisioning packages.
SDK_MANAGER_ARCHIVE = TOOLS / "commandlinetools-win-11479570_latest.zip"
SDK_MANAGER_URL = "https://dl.google.com/android/repository/commandlinetools-win-11479570_latest.zip"
SDK_MANAGER_SHA1 = "938b82035c25633e822bd4e048033a6b7816d3a8"
SDK_ROOT = TOOLS / "android-sdk"


def download_verified(url: str, target: Path, algorithm: str, expected: str) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    if target.is_file():
        digest = hashlib.new(algorithm, target.read_bytes()).hexdigest()
        if digest == expected:
            print(f"Using verified archive: {target.name}", flush=True)
            return
        target.unlink()
    temp = target.with_suffix(target.suffix + ".part")
    temp.unlink(missing_ok=True)
    digest = hashlib.new(algorithm)
    total = 0
    with urlopen(url, timeout=60) as response, temp.open("wb") as output:
        length = response.headers.get("Content-Length")
        expected_length = int(length) if length and length.isdigit() else None
        while chunk := response.read(1024 * 1024):
            output.write(chunk)
            digest.update(chunk)
            total += len(chunk)
            if expected_length:
                print(f"{target.name}: {total * 100 // expected_length}%", flush=True)
    if digest.hexdigest().lower() != expected:
        temp.unlink(missing_ok=True)
        raise RuntimeError(f"{algorithm} mismatch for {target.name}: {digest.hexdigest()}")
    temp.replace(target)
    print(f"Verified {target.name}: {total:,} bytes", flush=True)


def safe_extract(archive: Path, destination: Path) -> None:
    base = destination.resolve()
    with zipfile.ZipFile(archive) as zipped:
        for member in zipped.infolist():
            resolved = (destination / member.filename).resolve()
            if resolved != base and base not in resolved.parents:
                raise RuntimeError(f"Unsafe path in archive: {member.filename}")
        zipped.extractall(destination)


def main() -> None:
    if os.name != "nt":
        raise RuntimeError("This setup helper targets the current Windows workspace.")

    TOOLS.mkdir(parents=True, exist_ok=True)
    jdk_home = next(
        (path.parent.parent for path in TOOLS.rglob("java.exe") if "jdk" in path.parts),
        None,
    )
    if not jdk_home:
        download_verified(JDK_URL, JDK_ARCHIVE, "sha256", JDK_SHA256)
        destination = TOOLS / "jdk"
        destination.mkdir(parents=True, exist_ok=True)
        safe_extract(JDK_ARCHIVE, destination)
        java = next(destination.rglob("java.exe"), None)
        if not java:
            raise RuntimeError("JDK archive did not contain java.exe")
        jdk_home = java.parent.parent

    latest_sdkmanager = SDK_ROOT / "cmdline-tools" / "latest" / "bin" / "sdkmanager.bat"
    if not latest_sdkmanager.is_file():
        download_verified(SDK_URL, SDK_ARCHIVE, "sha1", SDK_SHA1)
        destination = TOOLS / "cmdline-tools-unpack"
        destination.mkdir(parents=True, exist_ok=True)
        safe_extract(SDK_ARCHIVE, destination)
        source = destination / "cmdline-tools"
        if not source.is_dir():
            raise RuntimeError("Command-line tools archive layout changed")
        target = SDK_ROOT / "cmdline-tools" / "latest"
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(source, target, dirs_exist_ok=True)

    # Provision with the established Java sdkmanager (13.0), not the new Android
    # CLI wrapper shipped in command-line tools 24.0.
    sdkmanager = SDK_ROOT / "cmdline-tools" / "13.0" / "bin" / "sdkmanager.bat"
    if not sdkmanager.is_file():
        download_verified(SDK_MANAGER_URL, SDK_MANAGER_ARCHIVE, "sha1", SDK_MANAGER_SHA1)
        destination = TOOLS / "cmdline-tools-13-unpack"
        destination.mkdir(parents=True, exist_ok=True)
        safe_extract(SDK_MANAGER_ARCHIVE, destination)
        source = destination / "cmdline-tools"
        if not source.is_dir():
            raise RuntimeError("Legacy command-line tools archive layout changed")
        target = SDK_ROOT / "cmdline-tools" / "13.0"
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(source, target, dirs_exist_ok=True)

    environment = os.environ.copy()
    environment["JAVA_HOME"] = str(jdk_home)
    environment["ANDROID_HOME"] = str(SDK_ROOT)
    environment["ANDROID_SDK_ROOT"] = str(SDK_ROOT)
    environment["PATH"] = str(jdk_home / "bin") + os.pathsep + environment.get("PATH", "")
    subprocess.run([str(jdk_home / "bin" / "java.exe"), "-version"], check=True, env=environment)

    platform_ready = (SDK_ROOT / "platforms" / "android-37.0" / "android.jar").is_file()
    build_tools_ready = (SDK_ROOT / "build-tools" / "37.0.0" / "aapt.exe").is_file()
    if not (platform_ready and build_tools_ready):
        command = [
            "cmd.exe", "/d", "/c", str(sdkmanager), f"--sdk_root={SDK_ROOT}",
            "platforms;android-37.0", "build-tools;37.0.0", "platform-tools",
        ]
        result = subprocess.run(command, check=False, env=environment, input="y\n" * 100, text=True)
        if result.returncode:
            # Java/Google HTTPS can be unavailable in managed Windows environments.
            # Fall back to checksum-verified official archives and install those locally.
            manual = ROOT / "scripts" / "install_sdk_packages.py"
            subprocess.run([sys.executable, str(manual)], check=True, env=environment)
        else:
            licenses = ["cmd.exe", "/d", "/c", str(sdkmanager), f"--sdk_root={SDK_ROOT}", "--licenses"]
            result = subprocess.run(licenses, check=False, env=environment, input="y\n" * 100, text=True)
            if result.returncode:
                raise SystemExit(result.returncode)

    print(f"JAVA_HOME={jdk_home}")
    print(f"ANDROID_SDK_ROOT={SDK_ROOT}")
    print("Toolchain ready for Gradle validation.")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"Toolchain setup failed: {error}", file=sys.stderr)
        raise
