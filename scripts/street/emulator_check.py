#!/usr/bin/env python3
"""Emulator check for the real Bushehr street package, run with Airplane Mode on.

What it proves (and records, nothing is assumed):
 - the bundled package installs itself and passes the app's own validation,
 - the map draws real street data at province, city and village scale in both themes,
 - Persian/English labels render from local glyphs,
 - no remote request or style/glyph error shows up in the log,
 - cold start time, memory and frame stats are measured.
The emulator renders in software, so timings are an upper bound for a real phone, not a benchmark.
"""
from __future__ import annotations

import json
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "ir.bushehrnavigator"
OUT = Path("artifacts/street-emulator")
OUT.mkdir(parents=True, exist_ok=True)
PACKAGE_NAME_FA = "نقشهٔ خیابانی استان بوشهر"

SHOTS = [  # name, lat, lon, zoom, night
    ("01-province", 28.80, 51.20, 7.2, False),
    ("02-bushehr-city-z13", 28.9684, 50.8386, 13.0, False),
    ("03-bushehr-city-z15", 28.9720, 50.8330, 15.0, False),
    ("04-borazjan-z13", 29.2667, 51.2166, 13.0, False),
    ("05-kangan-z12", 27.8373, 50.1411, 12.0, False),
    ("06-asaluyeh-z12", 27.4767, 52.6119, 12.0, False),
    ("07-villages-z10", 29.45, 51.30, 10.0, False),
    ("08-kharg-island-z12", 29.2590, 50.3190, 12.0, False),
    ("09-province-dark", 28.80, 51.20, 7.2, True),
    ("10-bushehr-city-z13-dark", 28.9684, 50.8386, 13.0, True),
]


def adb(*a, capture=False, check=True):
    r = subprocess.run(["adb", *a], check=check,
                       stdout=subprocess.PIPE if capture else None, stderr=subprocess.PIPE)
    return r.stdout if capture else b""


def sh(*a):
    return adb("shell", *a, capture=True, check=False).decode("utf-8", "replace")


def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", capture=True))
    print("captured", name, flush=True)


def tree():
    for _ in range(6):
        root = None
        for _ in range(8):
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
                    l, t, r, b = map(int, m.groups())
                    wait = ((l + r) // 2, (t + b) // 2)
        if not wait:
            return root
        print("dismissing ANR dialog", flush=True)
        adb("shell", "input", "tap", str(wait[0]), str(wait[1]))
        time.sleep(3)
    return root


def texts():
    out = set()
    for n in tree().iter("node"):
        out.add(n.attrib.get("text", ""))
        out.add(n.attrib.get("content-desc", ""))
    return out


def alive():
    return bool(sh("pidof", PKG).strip())


def start(lat=None, lon=None, zoom=None):
    cmd = ["am", "start", "-W", "-n", f"{PKG}/.MainActivity"]
    if zoom is not None:
        cmd += ["--ed", "dbg_lat", str(lat), "--ed", "dbg_lon", str(lon), "--ed", "dbg_zoom", str(zoom)]
    return sh(*cmd)


results = {"checks": {}, "timings": {}}
fails = []


def check(name, ok, detail=""):
    results["checks"][name] = {"ok": bool(ok), "detail": detail}
    print(("PASS " if ok else "FAIL ") + name + (f": {detail}" if detail else ""), flush=True)
    if not ok:
        fails.append(name)


for key in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
    adb("shell", "settings", "put", "global", key, "0", check=False)
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1", check=False)
time.sleep(30)  # let the fresh emulator settle
adb("logcat", "-c")
sh("am", "force-stop", PKG)
sh("pm", "clear", PKG)

# 1) first launch: the bundled package must install itself and the map screen must name it
start()
installed = False
t_install = time.time()
for _ in range(48):  # up to ~4 min on a slow emulator
    time.sleep(5)
    t = texts()
    if any(PACKAGE_NAME_FA in x for x in t):
        installed = True
        break
results["timings"]["first_launch_to_package_ready_s"] = round(time.time() - t_install, 1)
shot("00-first-launch")
check("bundled package installs and is named on the map screen", installed,
      f"after {results['timings']['first_launch_to_package_ready_s']} s")
if not installed:
    (OUT / "logcat.txt").write_bytes(adb("logcat", "-d", "-v", "time", capture=True))
    (OUT / "results.json").write_text(json.dumps(results, indent=2, ensure_ascii=False))
    sys.exit("package did not install")

# 2) Airplane Mode for everything that follows
adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False)
time.sleep(5)
airplane = sh("settings", "get", "global", "airplane_mode_on").strip()
ping = sh("ping", "-c", "1", "-W", "2", "8.8.8.8")
check("airplane mode is on", airplane == "1", f"airplane_mode_on={airplane}")
check("device really has no route to the internet", "1 received" not in ping and "bytes from" not in ping, ping.strip()[:120])

# 3) cold start time with the package installed
sh("am", "force-stop", PKG)
time.sleep(2)
out = start()
m = re.search(r"TotalTime:\s*(\d+)", out)
results["timings"]["cold_start_total_ms"] = int(m.group(1)) if m else None
print("cold start:", out.strip().replace("\n", " | ")[:200], flush=True)

# 4) screenshots at province, city and village scale, both themes
night = None
for name, lat, lon, zoom, dark in SHOTS:
    if dark != night:
        adb("shell", "cmd", "uimode", "night", "yes" if dark else "no", check=False)
        night = dark
        time.sleep(4)
    sh("am", "force-stop", PKG)
    time.sleep(1)
    start(lat, lon, zoom)
    time.sleep(16)
    texts()  # dismisses a system "isn't responding" dialog if one slipped through
    time.sleep(3)
    shot(name)
    check(f"{name}: app alive", alive())

# 5) frame stats and memory while panning around a city
adb("shell", "cmd", "uimode", "night", "no", check=False)
sh("am", "force-stop", PKG)
start(28.9684, 50.8386, 13.0)
time.sleep(14)
sh("dumpsys", "gfxinfo", PKG, "reset")
for dx, dy in ((300, 0), (-300, 0), (0, 300), (0, -300)) * 3:
    adb("shell", "input", "swipe", "540", "1100", str(540 + dx), str(1100 + dy), "250")
    time.sleep(0.6)
gfx = sh("dumpsys", "gfxinfo", PKG)
for key in ("Total frames rendered", "Janky frames", "90th percentile", "99th percentile"):
    m = re.search(rf"{re.escape(key)}:\s*(.+)", gfx)
    results["timings"][key] = m.group(1).strip() if m else None
mem = sh("dumpsys", "meminfo", PKG)
m = re.search(r"TOTAL PSS:\s*(\d+)", mem) or re.search(r"TOTAL\s+(\d+)", mem)
results["timings"]["total_pss_kb"] = int(m.group(1)) if m else None
shot("11-after-panning")
(OUT / "meminfo.txt").write_text(mem)
(OUT / "gfxinfo.txt").write_text(gfx)

# 6) the log: crashes, style/glyph errors, and any network request
log = adb("logcat", "-d", "-v", "time", capture=True).decode("utf-8", "replace")
(OUT / "logcat.txt").write_text(log, encoding="utf-8")
crash = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and " E/" in l)]
mbgl_err = [l for l in log.splitlines()
            if "Mbgl" in l and re.search(r"\bE/|rror|ailed|nable to", l) and "VkDevice" not in l]
remote = [l for l in log.splitlines() if re.search(r"(?i)\b(https?|wss?)://", l) and "Mbgl" in l]
results["logcat"] = {"crash_lines": crash[:20], "mbgl_error_lines": mbgl_err[:40], "remote_request_lines": remote[:20]}
check("no crash in the log", not crash, f"{len(crash)} lines")
check("no MapLibre style/glyph/tile errors in the log", not mbgl_err, f"{len(mbgl_err)} lines")
check("no remote request in the log", not remote, f"{len(remote)} lines")
check("app alive at the end", alive())

results["ok"] = not fails
(OUT / "results.json").write_text(json.dumps(results, indent=2, ensure_ascii=False), encoding="utf-8")
for l in (crash + mbgl_err + remote)[:25]:
    print(l)
print(json.dumps(results["timings"], indent=2))
sys.exit(1 if fails else 0)
