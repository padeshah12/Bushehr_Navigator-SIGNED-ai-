#!/usr/bin/env python3
"""Profile menu + Nearby places on the emulator (Airplane Mode). Takes BEFORE screenshots with the previous APK, then AFTER with the new one.
Ground truth for every Nearby check comes from the package's own places.jsonl (real OSM records); nothing is hand-listed.
Usage: nearby_emulator_check.py BEFORE.apk AFTER.apk places.jsonl   -> artifacts/ui-nearby/   (emulator, not a real phone)"""
import json, re, subprocess, sys, time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "ir.bushehrnavigator"; OUT = Path("artifacts/ui-nearby"); OUT.mkdir(parents=True, exist_ok=True)
BEFORE, AFTER, PLACES = sys.argv[1:4]
NAME_FA = "نقشهٔ خیابانی استان بوشهر"
CATS = {  # mirrors NearbyCategories.kt (a JVM unit test guards the Kotlin side)
    "fuel": ("پمپ بنزین", ["amenity:fuel"]), "restaurant": ("رستوران", ["amenity:restaurant", "amenity:fast_food", "amenity:food_court"]),
    "cafe": ("کافه", ["amenity:cafe"]), "hotel": ("هتل", ["tourism:hotel", "tourism:guest_house", "tourism:motel", "tourism:hostel", "tourism:apartment"]),
    "parking": ("پارکینگ", ["amenity:parking"]),
    "shop": ("فروشگاه", ["shop:supermarket", "shop:convenience", "shop:greengrocer", "shop:grocery", "shop:butcher", "shop:mall", "shop:department_store", "amenity:marketplace", "shop:clothes", "shop:shoes", "shop:fabric", "shop:mobile_phone", "shop:electronics", "shop:computer"]),
    "park": ("پارک", ["leisure:park", "leisure:garden", "leisure:playground"]), "pharmacy": ("داروخانه", ["amenity:pharmacy", "healthcare:pharmacy"])}
rows = [json.loads(l) for l in open(PLACES, encoding="utf-8") if l.strip()]
truth = {cid: [r for r in rows if r["category"] in keys and r.get("latitude") is not None] for cid, (_, keys) in CATS.items()}
results = {"checks": {}, "truth_counts": {k: len(v) for k, v in truth.items()}}; fails = []

def adb(*a, capture=False, check=True):
    r = subprocess.run(["adb", *a], check=check, stdout=subprocess.PIPE if capture else None, stderr=subprocess.PIPE)
    return r.stdout if capture else b""
def sh(*a): return adb("shell", *a, capture=True, check=False).decode("utf-8", "replace")
def check(name, ok, detail=""):
    results["checks"][name] = {"ok": bool(ok), "detail": detail}; print(("PASS " if ok else "FAIL ") + name + (f": {detail}" if detail else ""), flush=True)
    if not ok: fails.append(name)
def shot(n): (OUT / f"{n}.png").write_bytes(adb("exec-out", "screencap", "-p", capture=True)); print("captured", n, flush=True)
def nodes():
    for _ in range(6):
        adb("shell", "rm", "-f", "/sdcard/w.xml", check=False); adb("shell", "uiautomator", "dump", "/sdcard/w.xml", check=False)
        raw = adb("exec-out", "cat", "/sdcard/w.xml", capture=True, check=False)
        try: root = ET.fromstring(raw)
        except ET.ParseError: time.sleep(2); continue
        ns = list(root.iter("node"))
        for n in ns:
            if n.attrib.get("text") == "Wait":
                b = [int(x) for x in re.findall(r"\d+", n.attrib["bounds"])]; adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(3); break
        else: return ns
    return []
def texts(): return {n.attrib.get(k, "") for n in nodes() for k in ("text", "content-desc")}
def tap(label, exact=True):
    for n in nodes():
        for k in ("text", "content-desc"):
            v = n.attrib.get(k, "")
            if v and (v == label if exact else label in v):
                b = [int(x) for x in re.findall(r"\d+", n.attrib["bounds"])]; adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); return True
    return False
def start(*extra): return sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity", *extra)
def wait_package(timeout=300):
    end = time.time() + timeout
    while time.time() < end:
        if any(NAME_FA in t for t in texts()): return True
        time.sleep(5)
    return False
def night(on): adb("shell", "cmd", "uimode", "night", "yes" if on else "no", check=False); time.sleep(4)
def logs(tag): return adb("logcat", "-d", "-s", f"{tag}:I", capture=True, check=False).decode("utf-8", "replace").splitlines()

for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): adb("shell", "settings", "put", "global", k, "0", check=False)
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1", check=False)
time.sleep(20)

# ---- BEFORE (previous APK, same package data)
adb("install", "-r", BEFORE); sh("pm", "clear", PKG); start(); check("before: package installs", wait_package()); time.sleep(8)
night(False); shot("before-main-light"); night(True); shot("before-main-dark"); night(False)
sh("am", "force-stop", PKG)

# ---- AFTER
adb("install", "-r", AFTER); sh("pm", "clear", PKG); adb("logcat", "-c"); start()
check("after: package installs", wait_package()); time.sleep(10)
adb("shell", "cmd", "connectivity", "airplane-mode", "enable", check=False); sh("svc", "wifi", "disable"); sh("svc", "data", "disable"); time.sleep(4)
ping = sh("ping", "-c", "1", "-W", "2", "8.8.8.8")
check("airplane mode, no route to the internet", sh("settings", "get", "global", "airplane_mode_on").strip() == "1" and "bytes from" not in ping, ping.strip()[:100])
sh("am", "force-stop", PKG); start("--ed", "dbg_lat", "28.9", "--ed", "dbg_lon", "51.2", "--ed", "dbg_zoom", "6.2"); time.sleep(40)
t = texts()
check("home: search bar, profile button and 8 category chips", "پروفایل" in t and all(v[0] in t for v in CATS.values()), "")
check("home: no account/cloud wording", not any(x in " ".join(t) for x in ("Apple ID", "Google", "ورود", "حساب کاربری")), "")
shot("after-main-light"); night(True); shot("after-main-dark"); night(False)

# ---- profile menu
check("profile button opens the menu", tap("پروفایل")); time.sleep(2); t = texts(); shot("after-profile-menu-light")
for item in ("پروفایل محلی", "مکان‌های ذخیره‌شده", "نقشه‌های آفلاین", "تنظیمات", "حریم خصوصی و دربارهٔ برنامه"):
    check(f"menu has '{item}'", any(item in x for x in t))
check("menu has no invented account/cloud entries", not any(x in " ".join(t) for x in ("Apple ID", "Google Account", "iCloud", "گزارش")), "")
night(True); time.sleep(2); shot("after-profile-menu-dark"); night(False)
tap("حریم خصوصی و دربارهٔ برنامه", exact=False); time.sleep(2); t = texts(); shot("after-about")
check("privacy/about panel states the real facts", any("اینترنت لازم ندارند" in x for x in t) and any("OpenStreetMap" in x for x in t) and any("بررسی مجوز" in x for x in t), "")
sh("input", "keyevent", "KEYCODE_BACK"); time.sleep(1)
sh("am", "force-stop", PKG); start("--ed", "dbg_lat", "28.9", "--ed", "dbg_lon", "51.2", "--ed", "dbg_zoom", "6.2"); time.sleep(35)
tap("پروفایل"); time.sleep(2); tap("مکان‌های ذخیره‌شده", exact=False); time.sleep(3)
check("menu → saved places opens the Saved tab", any("ذخیره" in x for x in texts()))

# ---- Nearby over the WHOLE province view: total must equal the real records
sh("am", "force-stop", PKG); adb("logcat", "-c"); start("--ed", "dbg_lat", "28.75", "--ed", "dbg_lon", "51.5", "--ed", "dbg_zoom", "5.6"); time.sleep(40)
for cid, (title, _) in CATS.items():
    adb("logcat", "-c"); ok = tap(title); time.sleep(6)
    lg = [l for l in logs("NEARBY") if f"cat={cid} " in l]
    m = re.search(r"basis=(\w+) total=(\d+) shown=(\d+)", lg[-1]) if lg else None
    total = int(m.group(2)) if m else -1; shown = int(m.group(3)) if m else -1
    check(f"nearby {cid}: chip tapped and a search ran", ok and bool(m), lg[-1][-90:] if lg else "no NEARBY log")
    check(f"nearby {cid}: total equals the real record count ({len(truth[cid])}) when the whole province is visible", m and total == len(truth[cid]), f"app total={total}")
    check(f"nearby {cid}: shown = min(total, 60)", m and shown == min(total, 60), f"shown={shown}")
    t = texts(); shot(f"nearby-{cid}-province")
    names = {r["name"] for r in truth[cid]}
    listed = [x for x in t if x in names]
    results.setdefault("visible_rows_matching_records", {})[cid] = len(listed)
    tap(title)  # toggle off
    time.sleep(2)

# ---- Bushehr city: list, distances with a position, pin tap, place card, search-here, dark
sh("am", "force-stop", PKG); adb("logcat", "-c"); start("--ed", "dbg_lat", "28.9684", "--ed", "dbg_lon", "50.8385", "--ed", "dbg_zoom", "13.0"); time.sleep(40)
tap("پمپ بنزین"); time.sleep(6); t = texts(); shot("nearby-fuel-city-nogps-light")
lg = [l for l in logs("NEARBY") if "cat=fuel" in l]
check("city, no position: search is based on the map area and says so", bool(lg) and "basis=MAP_AREA" in lg[-1] and any("موقعیت شما در دسترس نیست" in x or "خارج از محدودهٔ نقشه" in x for x in t), lg[-1][-80:] if lg else "")
check("city, no position: no distance is shown", not any(re.search(r"[۰-۹]+ (متر|کیلومتر)$", x) for x in t))
night(True); time.sleep(3); shot("nearby-fuel-city-dark"); night(False)
# pan -> search here
adb("shell", "input", "swipe", "540", "1300", "540", "900", "400"); time.sleep(3); t = texts(); shot("nearby-search-here-pill")
check("after panning the map the 'search here' pill appears", any("جست‌وجو در این محدوده" in x for x in t))
adb("logcat", "-c"); tap("جست‌وجو در این محدوده"); time.sleep(5)
check("tapping it runs a new search", any("cat=fuel" in l for l in logs("NEARBY")))
# real position
sh("pm", "grant", PKG, "android.permission.ACCESS_FINE_LOCATION"); sh("pm", "grant", PKG, "android.permission.ACCESS_COARSE_LOCATION")
adb("emu", "geo", "fix", "50.8385", "28.9684", check=False); time.sleep(2)
sh("am", "force-stop", PKG); adb("logcat", "-c"); start("--ed", "dbg_lat", "28.9684", "--ed", "dbg_lon", "50.8385", "--ed", "dbg_zoom", "13.0"); time.sleep(35)
tap("موقعیت من"); time.sleep(8); adb("emu", "geo", "fix", "50.8385", "28.9684", check=False); time.sleep(4)
adb("logcat", "-c"); tap("پمپ بنزین"); time.sleep(8); t = texts(); shot("nearby-fuel-city-gps-light")
lg = [l for l in logs("NEARBY") if "cat=fuel" in l]
gps_ok = bool(lg) and "basis=USER" in lg[-1] and "distances=true" in lg[-1]
check("with a position inside the map area the search is centred on the user and shows distances", gps_ok, lg[-1][-90:] if lg else "no NEARBY log (position not delivered)")
if gps_ok: check("distance text is on screen", any(re.search(r"(متر|کیلومتر)", x) and re.search(r"[۰-۹]", x) for x in t))
# pick a row -> place card
names = {r["name"] for r in truth["fuel"]}
cand = [x for x in t if x in names]
if cand:
    tap(cand[0]); time.sleep(4); t2 = texts(); shot("nearby-place-card")
    check("opening a result shows that place's card", any("مسیر به اینجا" in x for x in t2) or any("ذخیرهٔ مکان" in x for x in t2), cand[0])
else: check("a result row is visible to open", False, "no row text matched a real fuel record")
tap("بستن نتایج")
t3 = texts(); check("closing the results removes the panel", not any("نزدیک‌ترین" in x or "محدودهٔ نقشه" in x for x in t3))
log = adb("logcat", "-d", "-v", "time", capture=True, check=False).decode("utf-8", "replace")
fatal = [l for l in log.splitlines() if "FATAL EXCEPTION" in l]
check("no crash", not fatal and bool(sh("pidof", PKG).strip()), str(fatal)[:150])
results["ok"] = not fails; results["fails"] = fails
(OUT / "results.json").write_text(json.dumps(results, indent=2, ensure_ascii=False), encoding="utf-8")
print("FAILED:", fails)
