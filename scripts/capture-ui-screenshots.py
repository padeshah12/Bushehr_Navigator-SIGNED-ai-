#!/usr/bin/env python3
"""Capture real Android emulator screenshots of every top-level app tab."""
from __future__ import annotations

import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

OUT = Path("artifacts/ui-screenshots")
OUT.mkdir(parents=True, exist_ok=True)
TABS = [
    ("map", "نقشه"),
    ("search", "جست‌وجو"),
    ("explore", "اکتشاف"),
    ("saved", "ذخیره‌ها"),
    ("settings", "تنظیمات"),
]

def adb(*args: str, capture: bool = False) -> bytes:
    result = subprocess.run(
        ["adb", *args],
        check=True,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.PIPE,
    )
    return result.stdout if capture else b""

def dump_hierarchy() -> ET.Element:
    adb("shell", "uiautomator", "dump", "--compressed", "/sdcard/window.xml")
    raw = adb("exec-out", "cat", "/sdcard/window.xml", capture=True)
    return ET.fromstring(raw)

def find_tab_bounds(root: ET.Element, label: str) -> tuple[int, int]:
    for node in root.iter("node"):
        if node.attrib.get("text") == label or node.attrib.get("content-desc") == label:
            bounds = node.attrib.get("bounds", "")
            # Android format: [left,top][right,bottom]
            import re
            match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
            if match:
                left, top, right, bottom = map(int, match.groups())
                return (left + right) // 2, (top + bottom) // 2
    visible = sorted({n.attrib.get("text", "") for n in root.iter("node") if n.attrib.get("text")})
    raise RuntimeError(f"Could not locate tab {label!r}. Visible text: {visible}")

# Start from a clean app process and open the launcher activity.
adb("shell", "am", "force-stop", "ir.bushehrnavigator")
adb("shell", "monkey", "-p", "ir.bushehrnavigator", "-c", "android.intent.category.LAUNCHER", "1")
time.sleep(7)

for filename, label in TABS:
    hierarchy = dump_hierarchy()
    x, y = find_tab_bounds(hierarchy, label)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(2.5)  # allow Compose transitions and MapLibre first-frame rendering
    (OUT / f"{filename}.png").write_bytes(adb("exec-out", "screencap", "-p", capture=True))
    print(f"Captured {filename}.png ({label}) at tap {x},{y}")

# Include a concise manifest so the artifact is self-describing.
(OUT / "README.txt").write_text(
    "Real screenshots captured from the Android Emulator by GitHub Actions.\n"
    "Device: Pixel 2 profile, API 35, x86_64.\n"
    "Tabs: map, search, explore, saved, settings.\n"
    "These are device screenshots, not mockups.\n",
    encoding="utf-8",
)
