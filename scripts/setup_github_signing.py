#!/usr/bin/env python3
"""Configure the repository Actions secrets for the persistent local APK signing key."""
from __future__ import annotations

import base64
import subprocess
import sys
from pathlib import Path


def main() -> int:
    root = Path(__file__).resolve().parents[1]
    props_path = root / "signing.local.properties"
    if not props_path.is_file():
        print(f"Missing local signing configuration: {props_path}", file=sys.stderr)
        return 2

    props: dict[str, str] = {}
    for line in props_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, value = line.split("=", 1)
            props[key.strip()] = value.strip()

    required = ("GKD_STORE_FILE", "GKD_STORE_PASSWORD", "GKD_KEY_ALIAS", "GKD_KEY_PASSWORD")
    missing = [name for name in required if not props.get(name)]
    if missing:
        print("Missing properties: " + ", ".join(missing), file=sys.stderr)
        return 2

    keystore = (root / props["GKD_STORE_FILE"]).resolve()
    if not keystore.is_file():
        print(f"Missing keystore: {keystore}", file=sys.stderr)
        return 2

    encoded = base64.b64encode(keystore.read_bytes()).decode("ascii")
    secrets = {
        "GKD_STORE_FILE_BASE64": encoded,
        "GKD_STORE_PASSWORD": props["GKD_STORE_PASSWORD"],
        "GKD_KEY_ALIAS": props["GKD_KEY_ALIAS"],
        "GKD_KEY_PASSWORD": props["GKD_KEY_PASSWORD"],
    }
    for name, value in secrets.items():
        result = subprocess.run(
            ["gh", "secret", "set", name, "--repo", "ccxxfun/GKD-XA-HB"],
            input=value,
            text=True,
            check=False,
        )
        if result.returncode:
            print(f"Failed to configure GitHub Actions secret {name}.", file=sys.stderr)
            return result.returncode
        print(f"Configured Actions secret {name}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
