#!/usr/bin/env python3
"""Align stable/beta update-channel identity with the current APK source version."""
from __future__ import annotations
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
build = (ROOT / "gkd-app/build.gradle.kts").read_text(encoding="utf-8")
code = int(re.search(r"versionCode\s*=\s*(\d+)", build)[1])
name = re.search(r'versionName\s*=\s*"([^"]+)"', build)[1]
for channel in ("stable", "beta"):
    path = ROOT / f"version/{channel}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    old_name = data["versionName"]
    old_code = data["versionCode"]
    expected_url = f"https://github.com/84593320z/GKD-XA/releases/download/v{name}/GKD-XA-v{name}.apk"
    if (old_name, old_code) != (name, code) or data.get("downloadUrl") != expected_url:
        description = f"- 更新红包账本配置纳入 GKD 原生完整备份恢复\n- 统一本地与 GitHub Actions 的 perf APK 签名，推送代码后自动构建性能版"
        logs = data.get("versionLogs", [])
        if not any(item.get("name") == name and item.get("code") == code for item in logs):
            logs.insert(0, {"name": name, "code": code, "desc": description})
        data.update({
            "versionCode": code,
            "versionName": name,
            "changelog": f"v{name}\n\n{description}",
            "downloadUrl": f"https://github.com/84593320z/GKD-XA/releases/download/v{name}/GKD-XA-v{name}.apk",
            "fileSize": 0,
            "sha256": None,
            "versionLogs": logs,
        })
        path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Updated {channel} metadata: {old_name}/{old_code} -> {name}/{code}")
    else:
        print(f"{channel} already targets {name}/{code}")
