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

import hashlib
import json
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "ir.bushehrnavigator"
OUT = Path("artifacts/street-emulator")
OUT.mkdir(parents=True, exist_ok=True)
PACKAGE_NAME_FA = "نقشهٔ خیابانی استان بوشهر"

sys.path.insert(0, str(Path(__file__).parent))
from reference_places import EXTRA_VIEWS, PLACES  # noqa: E402

# (name, lat, lon, zoom, dark, native). Coordinates are the cited Wikipedia ones (reference_places.py).
# native=False means the zoom is above the data's max zoom (14): the renderer only overzooms z14 tiles,
# so such a shot is NOT evidence of extra detail and is not counted as an independent zoom.
def ref(name):
    lat, lon = PLACES[name][:2]
    return lat, lon

SHOTS = [
    ("01-province-z7", 28.80, 51.20, 7.2, False, True),
    ("02-bushehr-z12", *ref("Bushehr"), 12.0, False, True),
    ("03-bushehr-z13", *ref("Bushehr"), 13.0, False, True),
    ("04-bushehr-z14", *ref("Bushehr"), 14.0, False, True),
    ("05-bushehr-z15-OVERZOOM-of-z14", *ref("Bushehr"), 15.0, False, False),
    ("06-borazjan-z13", *ref("Borazjan"), 13.0, False, True),
    ("07-ganaveh-z13", *ref("Ganaveh"), 13.0, False, True),
    ("08-deylam-z13", *ref("Deylam"), 13.0, False, True),
    ("09-kangan-z12", *ref("Kangan"), 12.0, False, True),
    ("10-kangan-z14", *ref("Kangan"), 14.0, False, True),
    ("11-asaluyeh-z12", *ref("Asaluyeh"), 12.0, False, True),
    ("12-jam-z13", *ref("Jam"), 13.0, False, True),
    ("13-dayyer-z13", *ref("Dayyer"), 13.0, False, True),
    ("14-khormoj-z13", *ref("Khormoj"), 13.0, False, True),
    ("15-ahram-z13", *ref("Ahram"), 13.0, False, True),
    ("16-bandar-rig-z13", *ref("Bandar Rig"), 13.0, False, True),
    ("17-shabankareh-z13", *ref("Shabankareh"), 13.0, False, True),
    ("18-kharg-island-z12", *EXTRA_VIEWS["Kharg Island"], 12.0, False, True),
    ("19-intercity-road-z10", 28.95, 51.05, 10.0, False, True),
    ("20-villages-z11", 29.45, 51.30, 11.0, False, True),
    ("21-province-dark-z7", 28.80, 51.20, 7.2, True, True),
    ("22-bushehr-z13-dark", *ref("Bushehr"), 13.0, True, True),
    ("23-kangan-z12-dark", *ref("Kangan"), 12.0, True, True),
    # stage 4: edges of the operational area (bbox 50.04,27.21,52.94,30.32) with coast, sea and the clip edge
    ("24-north-deylam-coast-z9", 30.05, 50.25, 9.0, False, True),
    ("25-east-hormozgan-edge-z9", 28.10, 52.80, 9.0, False, True),
    ("26-south-asaluyeh-z9", 27.35, 52.55, 9.0, False, True),
    ("27-west-coast-sea-z9", 29.00, 50.20, 9.0, False, True),
    ("28-kangan-coast-z9", 27.90, 51.90, 9.0, False, True),
    ("29-centre-province-z9", 28.80, 51.60, 9.0, False, True),
    ("30-bushehr-coast-sea-z11", 28.85, 50.70, 11.0, False, True),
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


def start(lat=None, lon=None, zoom=None, query=None):
    cmd = ["am", "start", "-W", "-n", f"{PKG}/.MainActivity"]
    if query is not None:
        cmd += ["--es", "dbg_query", query]
    if zoom is not None:
        cmd += ["--ed", "dbg_lat", str(lat), "--ed", "dbg_lon", str(lon), "--ed", "dbg_zoom", str(zoom)]
    return sh(*cmd)


results = {"checks": {}, "timings": {}, "shots": {}}
fails = []


def check(name, ok, detail=""):
    results["checks"][name] = {"ok": bool(ok), "detail": detail}
    print(("PASS " if ok else "FAIL ") + name + (f": {detail}" if detail else ""), flush=True)
    if not ok:
        fails.append(name)


def write_results():
    results["ok"] = not fails
    (OUT / "results.json").write_text(json.dumps(results, indent=2, ensure_ascii=False), encoding="utf-8")


def raw_stats():
    """Dominant-colour share of the whole screen, from a raw screencap (stdlib only)."""
    raw = adb("exec-out", "screencap", capture=True, check=False)
    w, h = struct.unpack("<II", raw[:8])
    hdr = len(raw) - w * h * 4
    px_ = raw[hdr:]
    counts = {}
    for i in range(0, len(px_), 4 * 37):
        counts[px_[i:i + 3]] = counts.get(px_[i:i + 3], 0) + 1
    tot = sum(counts.values())
    col, c = max(counts.items(), key=lambda kv: kv[1])
    return {"dominant_rgb": "#%02x%02x%02x" % tuple(col), "dominant_share": round(c / tot, 3), "distinct_sampled": len(counts)}




def sha(name):
    return hashlib.sha256((OUT / f"{name}.png").read_bytes()).hexdigest()


def screen_size():
    m = re.search(r"(\d+)x(\d+)", sh("wm", "size"))
    return (int(m.group(1)), int(m.group(2))) if m else (1080, 2400)


def last_camera(since_marker):
    log = adb("logcat", "-d", "-s", "BushehrDbg:I", capture=True).decode("utf-8", "replace")
    lines = [l for l in log.splitlines() if " final " in l]
    return lines[-1] if len(lines) > since_marker else None, len(lines)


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
for _ in range(48):
    time.sleep(5)
    if any(PACKAGE_NAME_FA in x for x in texts()):
        installed = True
        break
results["timings"]["first_launch_to_package_ready_s"] = round(time.time() - t_install, 1)
shot("00-first-launch")
check("bundled package installs and is named on the map screen", installed,
      f"after {results['timings']['first_launch_to_package_ready_s']} s")
if not installed:
    (OUT / "logcat.txt").write_bytes(adb("logcat", "-d", "-v", "time", capture=True))
    write_results()
    sys.exit("package did not install")

# 2) cut the network for real: airplane mode, wifi and mobile data off, and prove there is no route
adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False)
sh("svc", "wifi", "disable")
sh("svc", "data", "disable")
time.sleep(5)
airplane = sh("settings", "get", "global", "airplane_mode_on").strip()
ping = sh("ping", "-c", "1", "-W", "2", "8.8.8.8")
dns = sh("ping", "-c", "1", "-W", "2", "tile.openstreetmap.org")
check("airplane mode is on", airplane == "1", f"airplane_mode_on={airplane}")
check("no route to the internet (IP and DNS)", "bytes from" not in ping and "bytes from" not in dns,
      (ping.strip() + " | " + dns.strip())[:200])

# 3) the package survives closing the app: same files, no reinstall, cold start offline
def listing():
    return sh("run-as", PKG, "ls", "-l", "files/map-packages/bushehr-street/tiles.pmtiles").strip()

before = listing()
sh("am", "force-stop", PKG)
time.sleep(2)
out = start()
m = re.search(r"TotalTime:\s*(\d+)", out)
results["timings"]["cold_start_offline_total_ms"] = int(m.group(1)) if m else None
t0 = time.time()
ready = False
for _ in range(30):
    time.sleep(3)
    if any(PACKAGE_NAME_FA in x for x in texts()):
        ready = True
        break
results["timings"]["relaunch_to_package_named_s"] = round(time.time() - t0, 1)
after = listing()
check("package still installed after closing and cold-starting the app offline", ready and before == after and "tiles.pmtiles" in before,
      f"{before[-90:]!r} -> {after[-90:]!r}")
shot("00b-relaunch-offline")

# 4) every shot: fresh process, jump to cited coordinates, wait for the app's own camera log line
night = None
seen = {}
cam_markers = 0
w_px, h_px = screen_size()
for name, lat, lon, zoom, dark, native in SHOTS:
    if dark != night:
        adb("shell", "cmd", "uimode", "night", "yes" if dark else "no", check=False)
        night = dark
        time.sleep(4)
    attempts = []
    for attempt in range(1, 4):  # the camera hook can lose a race on a slow runner: retry, and RECORD every miss (never hidden)
        sh("am", "force-stop", PKG)
        time.sleep(1)
        start(lat, lon, zoom)
        line = None
        for _ in range(30):
            time.sleep(2)
            line, count = last_camera(cam_markers)
            if line:
                break
        if line:
            cam_markers = count
        texts()  # dismisses a system "isn't responding" dialog if one slipped through
        time.sleep(2)
        shot(name)
        h = sha(name)
        uni = raw_stats()
        ok_cam, detail = False, str(line)
        if line:
            mm = re.search(r"lat=([-\d.]+) lon=([-\d.]+) zoom=([-\d.]+)", line)
            if mm:
                clat, clon, cz = map(float, mm.groups())
                ok_cam = abs(clat - lat) < 1e-3 and abs(clon - lon) < 1e-3 and abs(cz - zoom) < 0.05
                detail = f"camera lat={clat:.5f} lon={clon:.5f} z={cz:.2f} vs wanted {lat:.5f},{lon:.5f},z{zoom}"
        attempts.append({"attempt": attempt, "camera_ok": ok_cam, "detail": detail})
        if ok_cam:
            break
    results.setdefault("camera_retries", {})[name] = attempts
    if len(attempts) > 1:
        detail = f"{detail} (matched on attempt {len(attempts)}; earlier attempts: {[a['detail'] for a in attempts[:-1]]})"
    check(f"{name}: app camera matches the cited place and zoom", ok_cam, detail)
    check(f"{name}: app alive", alive())
    results["shots"][name] = {"lat": lat, "lon": lon, "zoom": zoom, "dark": dark, "native_zoom_data": native,
                              "sha256": h, "camera_log": line, "screen_uniformity": uni}
    if h in seen:
        check(f"{name}: image differs from {seen[h]}", False, "identical SHA-256")
    seen.setdefault(h, name)
(OUT / "camera-hook.log").write_text(adb("logcat", "-d", "-s", "BushehrDbg:I", capture=True).decode("utf-8", "replace"), encoding="utf-8")
check("all shots are unique images", len(seen) == len(SHOTS), f"{len(seen)} unique of {len(SHOTS)}")

# 5) real interaction on a live map: zoom buttons, pan, runtime theme switch
adb("shell", "cmd", "uimode", "night", "no", check=False)
sh("am", "force-stop", PKG)
start(*ref("Bushehr"), 12.0)
time.sleep(18)
texts()
base_hash = None
interact = []
def px(fx, fy):
    return str(int(fx * w_px)), str(int(fy * h_px))
shot("30-interact-start"); interact.append(("30-interact-start", sha("30-interact-start")))
adb("shell", "input", "tap", *px(0.097, 0.324)); time.sleep(3); shot("31-after-zoom-in-button")
interact.append(("31-after-zoom-in-button", sha("31-after-zoom-in-button")))
adb("shell", "input", "tap", *px(0.097, 0.324)); time.sleep(3)
adb("shell", "input", "swipe", *px(0.5, 0.55), *px(0.2, 0.35), "400"); time.sleep(3); shot("32-after-pan")
interact.append(("32-after-pan", sha("32-after-pan")))
adb("shell", "input", "tap", *px(0.097, 0.387)); time.sleep(2)
adb("shell", "input", "tap", *px(0.097, 0.387)); time.sleep(2)
adb("shell", "input", "tap", *px(0.097, 0.387)); time.sleep(3); shot("33-after-zoom-out-button")
interact.append(("33-after-zoom-out-button", sha("33-after-zoom-out-button")))
adb("shell", "cmd", "uimode", "night", "yes", check=False); time.sleep(6); shot("34-theme-switched-live-dark")
interact.append(("34-theme-switched-live-dark", sha("34-theme-switched-live-dark")))
check("interaction shots all differ (zoom in, pan, zoom out, live theme change)",
      len({h for _, h in interact}) == len(interact), ", ".join(n for n, _ in interact))
check("app alive after interaction", alive())
results["interaction_note"] = "taps use screen fractions of the +/- buttons; gestures are single-finger swipes"

# 5b) the five bottom tabs, on the EMULATOR (this is not a real-phone test and does not replace one)
TABS = ["نقشه", "جست‌وجو", "اکتشاف", "ذخیره‌ها", "تنظیمات"]


def tap_label(label):
    for n in tree().iter("node"):
        if label in (n.attrib.get("text", ""), n.attrib.get("content-desc", "")):
            m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
            if m:
                l, t, r, b = map(int, m.groups())
                adb("shell", "input", "tap", str((l + r) // 2), str((t + b) // 2))
                return True
    return False


adb("shell", "cmd", "uimode", "night", "no", check=False)
sh("am", "force-stop", PKG)
start()
time.sleep(18)
texts()
sh("dumpsys", "gfxinfo", PKG, "reset")
tab_hashes = {}
for i, label in enumerate(TABS):
    found = tap_label(label)
    time.sleep(3)
    name = f"40-tab-{i + 1}"
    shot(name)
    tab_hashes[label] = sha(name)
    check(f"tab '{label}' found and tapped, app alive", found and alive(), "emulator")
check("the five tab screens are five different images", len(set(tab_hashes.values())) == len(TABS), "emulator")
tap_label("نقشه")
time.sleep(3)
for _ in range(6):
    adb("shell", "input", "swipe", *px(0.7, 0.5), *px(0.3, 0.5), "300")
    time.sleep(0.5)
    adb("shell", "input", "swipe", *px(0.3, 0.5), *px(0.7, 0.5), "300")
    time.sleep(0.5)
gfx = sh("dumpsys", "gfxinfo", PKG)
(OUT / "gfxinfo.txt").write_text(gfx)
tf = re.search(r"Total frames rendered:\s*(\d+)", gfx)
jk = re.search(r"Janky frames:\s*(\d+)\s*\(([\d.]+)%\)", gfx)
results["emulator_frame_stats"] = {"total_frames": int(tf.group(1)) if tf else None,
                                   "janky": int(jk.group(1)) if jk else None, "janky_pct": jk.group(2) if jk else None,
                                   "note": "emulator, software rendering; NOT a phone measurement"}


# 5c) STAGE 4 (EMULATOR ONLY, not a phone): UI geometry, search behaviour, state across tabs, repeated cold starts
dens_m = re.search(r"(\d+)", sh("wm", "density"))
density = int(dens_m.group(1)) if dens_m else 420
dp = density / 160.0
results["stage4"] = {"device": "emulator (CI), NOT a real phone", "density_dpi": density, "screen_px": [w_px, h_px]}


def nodes():
    out = []
    for n in tree().iter("node"):
        m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
        if m:
            l, t, r, b = map(int, m.groups())
            out.append({"text": n.attrib.get("text", ""), "desc": n.attrib.get("content-desc", ""),
                        "clickable": n.attrib.get("clickable") == "true", "l": l, "t": t, "r": r, "b": b})
    return out



adb("shell", "cmd", "uimode", "night", "no", check=False)
sh("am", "force-stop", PKG)
start()
time.sleep(15)
ui = {}
tab_x = {}
small = {}
for label in TABS:
    tap_label(label)
    time.sleep(3)
    ns = nodes()
    pers = [x for x in ns if re.search(r"[\u0600-\u06FF]", x["text"] + x["desc"])]
    clickables = [x for x in ns if x["clickable"]]
    tiny = [(x["text"] or x["desc"], round((x["r"] - x["l"]) / dp), round((x["b"] - x["t"]) / dp)) for x in clickables
            if (x["r"] - x["l"]) / dp < 48 or (x["b"] - x["t"]) / dp < 48]
    small[label] = tiny
    for x in ns:
        if x["text"] == label or x["desc"] == label:
            tab_x[label] = (x["l"] + x["r"]) // 2
    ui[label] = {"persian_nodes": len(pers), "clickable": len(clickables), "below_48dp": tiny,
                 "sample_texts": [x["text"] or x["desc"] for x in pers][:12]}
results["stage4"]["ui_per_tab"] = ui
order = sorted(tab_x, key=lambda k: -tab_x[k])  # right to left
results["stage4"]["tab_order_right_to_left"] = order
check("stage4 every tab shows Persian text", all(v["persian_nodes"] > 0 for v in ui.values()), "emulator")
check("stage4 tabs are laid out right-to-left (first tab rightmost)", len(tab_x) == 5 and order == TABS, f"{order}")
n_small = sum(len(v) for v in small.values())
results["stage4"]["touch_targets_below_48dp_total"] = n_small
print("touch targets below 48dp (INFO, not failed):", small, flush=True)

# ---- real place search (debug hook passes the Persian query because adb cannot type Persian)
def has_text(sub, among=None):
    return any(sub in t for t in (among if among is not None else texts()))


def tap_text_containing(sub):
    for n in tree().iter("node"):
        t = n.attrib.get("text", "") + n.attrib.get("content-desc", "")
        if sub in t:
            m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
            if m:
                l, t_, r, b = map(int, m.groups())
                adb("shell", "input", "tap", str((l + r) // 2), str((t_ + b) // 2))
                return True
    return False


def result_texts():
    """Texts on screen except the search field itself (its text is the typed query, not a result)."""
    out = set()
    for n in tree().iter("node"):
        if n.attrib.get("class", "").endswith("EditText"):
            continue
        out.update(x for x in (n.attrib.get("text", ""), n.attrib.get("content-desc", "")) if x)
    return sorted(out)


search = {}
results["places"] = search
QUERIES = [
    ("بوشهر", ["شهر"], "city"),
    ("برازجان", ["شهر"], "city"),
    ("عسلویه", ["شهر"], "town"),
    ("کنگان", [], "settlement"),
    ("گناوه", [], "settlement"),
    ("خارک", [], "island/town"),
    ("خورموج", ["شهر"], "town"),
    ("داروخانه", ["داروخانه"], "category word"),
    ("بیمارستان", ["بیمارستان"], "category word"),
    ("Bushehr", [], "English alias"),
]
for query, must, kind in QUERIES:
    sh("am", "force-stop", PKG)
    start(query=query)
    time.sleep(14)
    shot("43-search-" + str(QUERIES.index((query, must, kind))))
    got = result_texts()
    typed = any(n.attrib.get("text", "") == query for n in tree().iter("node"))
    none = any("نتیجه‌ای پیدا نشد" in t for t in got)
    n_cards = sum(1 for t in got if re.search(r"(شهر|روستا|آبادی|داروخانه|بیمارستان|مکان|جاده|محله|جزیره)", t)
                  and "نام شهر، روستا" not in t and "جست‌وجو" not in t)
    search[query] = {"kind": kind, "query_visible": typed, "no_results_message": none, "texts": got[:25]}
    check(f"places: search '{query}' ({kind}) returns results offline", typed and not none and n_cards > 0, f"{n_cards} result lines")

# open a result on the map, save it from the card, restart, and find it again in Saved
sh("am", "force-stop", PKG)
start(query="برازجان")
time.sleep(14)
tap_text_containing("شهر")  # the category line of the first result row (the typed query sits in the field)
time.sleep(5)
shot("44-place-on-map")
on_map_card = has_text("ذخیرهٔ مکان") or has_text("حذف از ذخیره‌ها")
check("places: tapping a result opens it on the map with a place card", on_map_card, "card has the save button")
tap_label("ذخیرهٔ مکان")
time.sleep(2)
check("places: the card shows the place as saved afterwards", has_text("حذف از ذخیره‌ها"), "")
sh("am", "force-stop", PKG)
start()
time.sleep(14)
tap_label("ذخیره‌ها")
time.sleep(3)
shot("45-saved-after-restart")
sv = sorted(t for t in texts() if t)
search["saved_after_restart"] = sv[:20]
check("places: the saved place is still there after a restart", has_text("برازجان", sv) and not has_text("هنوز مکانی ذخیره نکرده‌ای", sv), "")
tap_text_containing("برازجان")
time.sleep(5)
shot("46-saved-opens-on-map")
check("places: a saved place opens on the map again", has_text("حذف از ذخیره‌ها") or has_text("ذخیرهٔ مکان"), "")

# Explore: counts must be real, and a category must list real places
tap_label("اکتشاف")
time.sleep(3)
shot("47-explore")
adb("shell", "input", "swipe", "540", "1700", "540", "500", "400")  # the pharmacy row is below the first screen
time.sleep(2)
ex = sorted(t for t in texts() if t)
search["explore_texts"] = ex[:40]
check("places: Explore shows Persian categories with real counts", has_text("داروخانه", ex) and not has_text("در حال آماده‌سازی", ex), "")
tap_text_containing("داروخانه")
time.sleep(4)
shot("48-explore-pharmacy")
check("places: an Explore category lists real places", has_text("اکتشاف: داروخانه") and not has_text("نتیجه‌ای پیدا نشد"), "")

# repeated cold starts (emulator, software rendering)
starts = []
for i in range(5):
    sh("am", "force-stop", PKG)
    time.sleep(2)
    o = start()
    mt = re.search(r"TotalTime:\s*(\d+)", o)
    mw = re.search(r"WaitTime:\s*(\d+)", o)
    starts.append({"total_ms": int(mt.group(1)) if mt else None, "wait_ms": int(mw.group(1)) if mw else None})
    time.sleep(6)
results["stage4"]["cold_starts_5x_emulator"] = starts
check("stage4 five cold starts all completed and the app is alive", all(x["total_ms"] for x in starts) and alive(), str(starts))

# 6) memory and logs
mem = sh("dumpsys", "meminfo", PKG)
m = re.search(r"TOTAL PSS:\s*(\d+)", mem) or re.search(r"TOTAL\s+(\d+)", mem)
results["timings"]["total_pss_kb"] = int(m.group(1)) if m else None
(OUT / "meminfo.txt").write_text(mem)
results["frame_rate"] = "NOT MEASURED on a real device (emulator frame stats, if any, are under emulator_frame_stats)"

log = adb("logcat", "-d", "-v", "time", capture=True).decode("utf-8", "replace")
(OUT / "logcat.txt").write_text(log, encoding="utf-8")
crash = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and " E/" in l)]
mbgl_err = [l for l in log.splitlines()
            if "Mbgl" in l and re.search(r"\bE/|rror|ailed|nable to", l) and "VkDevice" not in l]
remote = [l for l in log.splitlines() if re.search(r"(?i)\b(https?|wss?)://", l) and "Mbgl" in l]
# Only this app and its map engine count; Google Play services on the emulator image retry its own
# servers while offline, which says nothing about Bushehr Navigator.
network = [l for l in log.splitlines()
           if re.search(r"(?i)HttpRequest|Mbgl-HTTP|UnknownHost|ConnectException", l) and ("Mbgl" in l or PKG in l)]
results["logcat"] = {"crash_lines": crash[:20], "mbgl_error_lines": mbgl_err[:40], "remote_request_lines": remote[:20],
                     "network_lines": network[:20]}
check("no crash in the log", not crash, f"{len(crash)} lines")
check("no MapLibre style/glyph/tile errors in the log", not mbgl_err, f"{len(mbgl_err)} lines")
check("no remote request or network error in the log", not remote and not network, f"{len(remote)}+{len(network)} lines")
check("app alive at the end", alive())

write_results()
for l in (crash + mbgl_err + remote + network)[:25]:
    print(l)
print(json.dumps(results["timings"], indent=2))
sys.exit(1 if fails else 0)
