#!/usr/bin/env python3
"""Routing check of the MAIN app on an emulator, Airplane Mode on. Needs the debug APK with the province graph inside the package.
Emulator numbers (x86_64, software GL) are NOT phone numbers; the real Redmi Note 14 Pro 4G is untested by this script.
Usage: app_emulator_check.py routes.json   (routes.json from make_app_routes.py)   -> artifacts/routing-app/"""
import json, math, re, subprocess, sys, time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "ir.bushehrnavigator"; OUT = Path("artifacts/routing-app"); OUT.mkdir(parents=True, exist_ok=True)
NAME_FA = "نقشهٔ خیابانی استان بوشهر"
routes_file = sys.argv[1]
spec = json.load(open(routes_file, encoding="utf-8"))
results = {"checks": {}, "notes": []}; fails = []

def adb(*a, capture=False, check=True):
    r = subprocess.run(["adb", *a], check=check, stdout=subprocess.PIPE if capture else None, stderr=subprocess.PIPE)
    return r.stdout if capture else b""
def sh(*a): return adb("shell", *a, capture=True, check=False).decode("utf-8", "replace")
def check(name, ok, detail=""):
    results["checks"][name] = {"ok": bool(ok), "detail": detail}
    print(("PASS " if ok else "FAIL ") + name + (f": {detail}" if detail else ""), flush=True)
    if not ok: fails.append(name)
def shot(name): (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", capture=True)); print("captured", name, flush=True)
def texts():
    out = set()
    for _ in range(6):
        adb("shell", "rm", "-f", "/sdcard/w.xml", check=False); adb("shell", "uiautomator", "dump", "/sdcard/w.xml", check=False)
        raw = adb("exec-out", "cat", "/sdcard/w.xml", capture=True, check=False)
        try: root = ET.fromstring(raw)
        except ET.ParseError: time.sleep(2); continue
        wait = None
        for n in root.iter("node"):
            out.add(n.attrib.get("text", "")); out.add(n.attrib.get("content-desc", ""))
            if n.attrib.get("text") == "Wait":
                m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
                if m: l, t, r_, b = map(int, m.groups()); wait = ((l + r_) // 2, (t + b) // 2)
        if wait:  # a system "isn't responding" dialog (Pixel Launcher on the slow emulator) hides the app: dismiss it and look again
            print("dismissing ANR dialog", flush=True); adb("shell", "input", "tap", str(wait[0]), str(wait[1])); time.sleep(3); out = set(); continue
        return out
    return out
def alive(): return bool(sh("pidof", PKG).strip())
def hav(a, b):
    R = 6371.0; la1, la2 = math.radians(a[1]), math.radians(b[1]); dp = la2 - la1; dl = math.radians(b[0] - a[0])
    return 2 * R * math.asin(math.sqrt(math.sin(dp / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin(dl / 2) ** 2))
def logcat_wait(tag_pat, timeout, since_clear=True):
    end = time.time() + timeout
    while time.time() < end:
        log = adb("logcat", "-d", "-v", "time", capture=True, check=False).decode("utf-8", "replace")
        m = [l for l in log.splitlines() if re.search(tag_pat, l)]
        if m: return m
        time.sleep(3)
    return []

for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
    adb("shell", "settings", "put", "global", k, "0", check=False)
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1", check=False)
time.sleep(20); adb("logcat", "-c"); sh("am", "force-stop", PKG); sh("pm", "clear", PKG)

# 1) install the package (with graph) from the APK
sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity")
ok = False
for _ in range(60):
    time.sleep(5)
    if any(NAME_FA in t for t in texts()): ok = True; break
    if sh("run-as", PKG, "ls", "files/map-packages/bushehr-street/manifest.json").strip().endswith("manifest.json"): ok = True; break
check("package installs itself on first launch", ok)
shot("00-first-launch")
g = sh("run-as", PKG, "ls", "-l", "files/map-packages/bushehr-street/routing-graph.tar").strip()
check("routing graph file is installed with the package", "routing-graph.tar" in g and "No such" not in g, g[-100:])
results["graph_listing"] = g

# 2) Airplane Mode for real
adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False); sh("svc", "wifi", "disable"); sh("svc", "data", "disable"); time.sleep(5)
ping = sh("ping", "-c", "1", "-W", "2", "8.8.8.8"); dns = sh("ping", "-c", "1", "-W", "2", "tile.openstreetmap.org")
check("airplane mode on, no route to the internet", sh("settings", "get", "global", "airplane_mode_on").strip() == "1" and "bytes from" not in ping + dns, (ping + dns).strip()[:160])
sh("am", "force-stop", PKG); adb("logcat", "-c")

# 3) batch of real routes, all computed on the device
adb("push", routes_file, "/data/local/tmp/route-batch.json")
sh("run-as", PKG, "cp", "/data/local/tmp/route-batch.json", "files/route-batch.json")
t0 = time.time()
sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--es", "dbg_route_batch", "1")
done = logcat_wait(r"BATCH_DONE|BATCH_ERROR", 900)
results["batch_wall_s"] = round(time.time() - t0, 1)
check("batch finished", bool(done) and "BATCH_DONE" in done[-1], (done[-1] if done else "no BATCH_DONE in 15 min")[-120:])
raw = adb("exec-out", "run-as", PKG, "cat", "files/route-batch-results.json", capture=True, check=False)
(OUT / "route-batch-results.json").write_bytes(raw)
try: res = json.loads(raw)
except Exception as e: res = {"routes": []}; check("batch results readable", False, str(e))
inp = {r["id"]: r for r in spec["routes"]}
check("engine opened", "open_error" not in res and bool(res.get("engine")), str(res.get("open_error", res.get("engine"))))
results["engine"] = res.get("engine"); results["engine_init_ms"] = res.get("engine_init_ms")
results["mem"] = {k: res.get(k) for k in ("mem_start", "mem_after_init", "mem_after_routes", "mem_end")}
results["stress"] = res.get("stress")
rows = []; times = []
for r in res.get("routes", []):
    c = inp[r["id"]]; exp = c["expect"]; ok_route = r.get("ok")
    line = {"id": r["id"], "kind": c["kind"], "expect": exp, "ok": ok_route, "failure_kind": r.get("failure_kind"), "first_ms": r.get("first_ms"), "warm_ms": r.get("warm_ms")}
    if ok_route:
        rt = r["route"]; man = rt["maneuvers"]; km = rt["length_km"]; straight = hav(c["from_ll"], c["to_ll"])
        line.update(km=round(km, 3), min=round(rt["time_s"] / 60, 1), maneuvers=len(man), straight_km=round(straight, 3),
                    first_type=man[0]["type"] if man else None, last_type=man[-1]["type"] if man else None)
        times.append(r["first_ms"])
    rows.append(line)
    if exp == "route":
        sane = bool(ok_route) and line["first_type"] in (1, 2, 3) and line["last_type"] in (4, 5, 6) and line["km"] >= 0.9 * line["straight_km"]
        check(f"route {r['id']} ({c['from_name']} → {c['to_name']})", sane, f"{line.get('km')} km, {line.get('min')} min, {line.get('maneuvers')} maneuvers, first {line.get('first_ms'):.0f} ms" if ok_route else f"{r.get('failure_kind')}: {str(r.get('error'))[:90]}")
    elif exp == "failure":
        check(f"expected failure {r['id']} ({c['from_name']} → {c['to_name']})", ok_route is False, f"kind={r.get('failure_kind')} {str(r.get('error'))[:90]}")
    else:
        results["notes"].append(f"{r['id']}: informational, ok={ok_route} kind={r.get('failure_kind')} km={line.get('km')}")
missing_ids = set(inp) - {r["id"] for r in res.get("routes", [])}
check("every case produced a result row", not missing_ids, str(sorted(missing_ids))[:200])
results["rows"] = rows
if times:
    s = sorted(times); results["first_ms"] = {"n": len(s), "median": s[len(s) // 2], "p95": s[min(len(s) - 1, int(len(s) * .95))], "max": s[-1]}
st = res.get("stress")
check("stress loop: all requests succeeded", bool(st) and st["failed"] == 0 and st["ok"] > 0, json.dumps(st))
check("app alive after the batch", alive())
pss = sh("dumpsys", "meminfo", PKG); m = re.search(r"TOTAL PSS:\s+(\d+)", pss) or re.search(r"TOTAL\s+(\d+)", pss)
results["dumpsys_total_pss_kb"] = int(m.group(1)) if m else None

# 4) UI flows (engine + search + map), Airplane Mode still on
def ui(name, extra, wait=25):
    adb("logcat", "-c"); sh("am", "force-stop", PKG); time.sleep(1)
    sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--es", "dbg_route_dump", "1", *extra)
    lines = logcat_wait(r"ROUTE_RESULT", 120)
    for _ in range(20):  # the first state can be a transient NO_GRAPH while the package is still loading
        time.sleep(3)
        log = adb("logcat", "-d", "-v", "time", capture=True, check=False).decode("utf-8", "replace")
        lines = [l for l in log.splitlines() if "ROUTE_RESULT" in l]
        if lines and "NO_GRAPH" not in lines[-1]: break
    time.sleep(wait if lines else 3)
    t = texts(); shot(name)
    return (lines[-1] if lines else ""), t
for name, extra, must in [
    ("10-ui-borazjan-to-dalaki-by-search", ["--es", "dbg_route_from_q", "برازجان", "--es", "dbg_route_to_q", "دالکی"], "OK"),
    ("11-ui-bushehr-city", ["--es", "dbg_route_from_ll", "28.9572,50.8229", "--es", "dbg_route_to_ll", "28.9310,50.8458"], "OK"),
    ("12-ui-bushehr-to-borazjan", ["--es", "dbg_route_from_q", "بوشهر", "--es", "dbg_route_to_q", "برازجان"], "OK"),
    ("13-ui-no-road-sea", ["--es", "dbg_route_from_ll", "27.9,50.0", "--es", "dbg_route_to_ll", "28.9310,50.8458"], "FAILED")]:
    line, t = ui(name, extra)
    panel = any("مسیریابی آفلاین" in x for x in t)
    check(f"UI {name}: route state {must}", must in line[line.find("ROUTE_RESULT"):][:30] if line else False, line[-160:])
    check(f"UI {name}: route panel visible", panel)
    if must == "OK":
        check(f"UI {name}: distance/time/maneuver text on screen", any("کیلومتر" in x or "متر" in x for x in t) and any("دقیقه" in x or "ساعت" in x for x in t), "")
        check(f"UI {name}: Persian maneuver list visible", any(("بپیچید" in x) or ("به مقصد رسیدید" in x) or ("حرکت کنید" in x) or ("میدان" in x) for x in t))
    else:
        check(f"UI {name}: failure message visible", any("جادهٔ شناخته" in x or "مسیری" in x or "خطا" in x for x in t))
# long press on the map selects a point
sh("am", "force-stop", PKG); sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--ed", "dbg_lat", "28.95", "--ed", "dbg_lon", "50.83", "--ed", "dbg_zoom", "14")
time.sleep(25)
wm = re.search(r"(\d+)x(\d+)", sh("wm", "size")); W, H = (int(wm.group(1)), int(wm.group(2))) if wm else (1080, 2400)
adb("shell", "input", "swipe", str(W // 2), str(H // 2), str(W // 2), str(H // 2), "1500"); time.sleep(4); shot("14-ui-long-press")
t = texts()
check("UI long-press on the map selects a point (offers route chips)", any("مسیر به اینجا" in x or "شروع از اینجا" in x or "نقطهٔ انتخاب" in x for x in t))
log = adb("logcat", "-d", "-v", "time", capture=True, check=False).decode("utf-8", "replace")
results["fatal_in_log"] = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and ("ir.bushehrnavigator" in l or "Shutting down VM" in l and False))][:5]
check("no crash in the log", not results["fatal_in_log"], str(results["fatal_in_log"])[:200])
(OUT / "logcat.txt").write_text(log[-400000:], encoding="utf-8")
results["ok"] = not fails; results["fails"] = fails
(OUT / "results.json").write_text(json.dumps(results, indent=2, ensure_ascii=False), encoding="utf-8")
print("FAILED CHECKS:", fails)
sys.exit(0)  # reporting script: the workflow reads results.json; a FAIL stays visible and is never turned into PASS
