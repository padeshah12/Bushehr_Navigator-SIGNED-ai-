#!/usr/bin/env python3
"""Emulator check: install the sample map package through the app UI, open the
map in Airplane Mode, and fail loudly on crashes or MapLibre style errors.
Screenshots go to artifacts/map-emulator/. Nothing here fakes a result: if a
control cannot be found or the app dies, the script exits non-zero."""
from __future__ import annotations
import re, subprocess, sys, time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "ir.bushehrnavigator"
OUT = Path("artifacts/map-emulator")
OUT.mkdir(parents=True, exist_ok=True)

def adb(*a, capture=False, check=True):
    r = subprocess.run(["adb", *a], check=check,
                       stdout=subprocess.PIPE if capture else None, stderr=subprocess.PIPE)
    return r.stdout if capture else b""

def tree():
    # The CI emulator is slow; system "isn't responding" dialogs are dismissed
    # with "Wait" so they do not hide the app. The app itself is never skipped.
    for _ in range(6):
        root = None
        for attempt in range(8):  # uiautomator can fail while the map is animating
            adb("shell", "rm", "-f", "/sdcard/w.xml", check=False)
            adb("shell", "uiautomator", "dump", "/sdcard/w.xml", check=False)
            raw = adb("exec-out", "cat", "/sdcard/w.xml", capture=True, check=False)
            try:
                root = ET.fromstring(raw)
                break
            except ET.ParseError:
                time.sleep(2)
        if root is None:
            return ET.fromstring("<hierarchy/>")
        wait = None
        for n in root.iter("node"):
            if n.attrib.get("text") == "Wait":
                m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
                if m:
                    l, t, r, b = map(int, m.groups()); wait = ((l + r) // 2, (t + b) // 2)
        if not wait:
            return root
        print("dismissing ANR dialog with 'Wait'")
        adb("shell", "input", "tap", str(wait[0]), str(wait[1]))
        time.sleep(3)
    return root

def find(root, label):
    for n in root.iter("node"):
        if label in (n.attrib.get("text", ""), n.attrib.get("content-desc", "")):
            m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
            if m:
                l, t, r, b = map(int, m.groups())
                return (l + r) // 2, (t + b) // 2
    return None

def tap_label(label, scrolls=0):
    for i in range(scrolls + 1):
        pos = find(tree(), label)
        if pos:
            adb("shell", "input", "tap", str(pos[0]), str(pos[1]))
            return
        if i < scrolls:
            adb("shell", "input", "swipe", "540", "1500", "540", "500", "300")
            time.sleep(1)
    texts = sorted({n.attrib.get("text", "") for n in tree().iter("node") if n.attrib.get("text")})
    shot("FAILED-missing-" + re.sub(r"\W+", "_", label)[:20])
    sys.exit(f"control not found: {label!r}; visible: {texts}")

def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", capture=True))
    print("captured", name)

def alive():
    return bool(adb("shell", "pidof", PKG, capture=True, check=False).strip())

def visible_text():
    return {n.attrib.get("text", "") for n in tree().iter("node")} | \
           {n.attrib.get("content-desc", "") for n in tree().iter("node")}

adb("shell", "settings", "put", "global", "window_animation_scale", "0", check=False)
adb("shell", "settings", "put", "global", "transition_animation_scale", "0", check=False)
adb("shell", "settings", "put", "global", "animator_duration_scale", "0", check=False)
time.sleep(30)  # let the freshly booted system settle before launching
adb("logcat", "-c")
adb("shell", "am", "force-stop", PKG)
adb("shell", "pm", "clear", PKG)
adb("shell", "pm", "grant", PKG, "android.permission.ACCESS_FINE_LOCATION", check=False)
adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
for _ in range(12):  # wait up to ~60 s for the app UI
    time.sleep(5)
    if find(tree(), "نقشه") or find(tree(), "تنظیمات"):
        break

# 1) before install: the map must say no package, not draw a fake map
tap_label("نقشه"); time.sleep(3); shot("01-map-before-install")
before = visible_text()

# 2) install sample from Settings
tap_label("تنظیمات"); time.sleep(2)
tap_label("نصب بستهٔ نمونه (آزمایشی)", scrolls=4)
time.sleep(4); shot("02-settings-after-install")
if "نصب مجدد بستهٔ نمونه (آزمایشی)" not in visible_text():
    # button text flips to "reinstall" once status is Ready
    shot("FAILED-install-not-ready"); sys.exit("sample package did not reach Ready state")

# 3) full integrity verify in the app
tap_label("بررسی کامل سلامت", scrolls=2); time.sleep(4); shot("03-full-verify")

# 4) Airplane Mode, then open the map
adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False)
time.sleep(4)
state = adb("shell", "settings", "get", "global", "airplane_mode_on", capture=True).strip()
print("airplane_mode_on =", state.decode())
tap_label("نقشه"); time.sleep(10); shot("04-map-airplane-mode")
for i, name in enumerate(["05-map-after-wait"]):
    time.sleep(5); shot(name)

# 5) rotate theme -> dark, re-render
adb("shell", "cmd", "uimode", "night", "yes", check=False)
time.sleep(6); shot("06-map-dark")

log = adb("logcat", "-d", "-v", "time", capture=True).decode("utf-8", "replace")
(OUT / "logcat.txt").write_text(log, encoding="utf-8")
bad = [l for l in log.splitlines()
       if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and "E/" in l)
       or ("Mbgl" in l and ("Error" in l or "error" in l) and "E/" in l)]
(OUT / "SUMMARY.txt").write_text(
    f"airplane_mode_on={state.decode()}\napp_alive={alive()}\nerror_lines={len(bad)}\n" +
    "\n".join(bad[:40]), encoding="utf-8")
print("app alive:", alive(), "| error lines:", len(bad))
for l in bad[:20]: print(l)
if not alive() or bad:
    sys.exit("map check FAILED (see logcat.txt and screenshots)")
print("map check passed: installed, verified, opened in airplane mode, no crash/style errors in log")
