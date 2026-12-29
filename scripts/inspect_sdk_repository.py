"""Inspect official Google SDK package metadata for manual recovery."""

from __future__ import annotations

import xml.etree.ElementTree as ET
from urllib.request import urlopen


URL = "https://dl.google.com/android/repository/repository2-3.xml"
TARGETS = {"platforms;android-37.0", "platforms;android-37", "build-tools;37.0.0", "platform-tools"}


def text(node: ET.Element, leaf: str) -> str | None:
    for child in node.iter():
        if child.tag.rsplit("}", 1)[-1] == leaf and child.text:
            return child.text.strip()
    return None


with urlopen(URL, timeout=60) as response:
    data = response.read()

root = ET.fromstring(data)
for node in root.iter():
    if node.tag.rsplit("}", 1)[-1] != "remotePackage":
        continue
    path = node.attrib.get("path")
    if path not in TARGETS:
        continue
    print(f"PACKAGE {path}")
    for archive in node.iter():
        if archive.tag.rsplit("}", 1)[-1] != "archive":
            continue
        os_name = text(archive, "host-os")
        if os_name is not None and os_name != "windows":
            continue
        print(f"  url={text(archive, 'url')}")
        print(f"  checksum={text(archive, 'checksum')}")
        print(f"  size={text(archive, 'size')}")
    print(f"  revision={text(node, 'major')}.{text(node, 'minor')}.{text(node, 'micro')}")
