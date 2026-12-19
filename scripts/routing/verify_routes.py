#!/usr/bin/env python3
"""R1: judge the routes an engine produced on the device against the OSM extract the graph was built from.

Independent checks (no second routing engine, no hand-written expectations):
  * endpoints snap near the requested POIs, length is plausible against the straight line
  * first maneuver is a start, last is a destination
  * left/right maneuver types agree with the geometry of the route shape at that point
  * every street name spoken in a maneuver exists as an OSM name/name:fa/name:en/ref within 50 m of the maneuver point
  * roundabout maneuvers happen on a real junction=roundabout way
  * the shape never runs against a oneway way (when no bidirectional way is within 12 m)
Usage: verify_routes.py results.json highways.geojsonseq routes.json out_prefix
Exit code is 0 even with findings: this script reports, humans (and the report) decide.
"""
import json, math, sys, unicodedata, statistics
from collections import defaultdict

res = json.load(open(sys.argv[1])); routes_in = {r["id"]: r for r in json.load(open(sys.argv[3]))["routes"]}
LAT0 = 28.9; KX = 111320 * math.cos(math.radians(LAT0)); KY = 110574
def xy(p): return (p[0] * KX, p[1] * KY)
def hav(a, b):
    R = 6371000.0; la1, la2 = math.radians(a[1]), math.radians(b[1]); dl = math.radians(b[0] - a[0]); dp = la2 - la1
    return 2 * R * math.asin(math.sqrt(math.sin(dp / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin(dl / 2) ** 2))
def brg(a, b):
    ax, ay = xy(a); bx, by = xy(b); return (math.degrees(math.atan2(bx - ax, by - ay)) + 360) % 360
def angdiff(a, b): return ((a - b + 540) % 360) - 180
def norm(s): return unicodedata.normalize("NFKC", s).replace("ي", "ی").replace("ك", "ک").strip().lower()

def decode(s):
    out = []; i = lat = lon = 0
    while i < len(s):
        for ax in (0, 1):
            sh = r = 0
            while True:
                b = ord(s[i]) - 63; i += 1; r |= (b & 0x1f) << sh; sh += 5
                if b < 0x20: break
            d = ~(r >> 1) if r & 1 else r >> 1
            if ax == 0: lat += d
            else: lon += d
        out.append((lon / 1e6, lat / 1e6))
    return out

ways = []; grid = defaultdict(list); CELL = 0.002
for line in open(sys.argv[2], encoding="utf-8"):
    line = line.strip().lstrip("\x1e")
    if not line: continue
    f = json.loads(line); p = f.get("properties", {}); g = f.get("geometry")
    if not g or g["type"] != "LineString" or "highway" not in p: continue
    names = {norm(p[k]) for k in ("name", "name:fa", "name:en", "alt_name", "ref", "official_name") if p.get(k)}
    ow = p.get("oneway") in ("yes", "1", "true") or p.get("junction") in ("roundabout", "circular") or p.get("highway") == "motorway"
    wi = len(ways); ways.append({"id": f.get("id"), "c": g["coordinates"], "names": names, "oneway": ow, "rb": p.get("junction") in ("roundabout", "circular"), "hw": p["highway"]})
    for si in range(len(g["coordinates"]) - 1):
        a, b = g["coordinates"][si], g["coordinates"][si + 1]
        for cx in {int(a[0] / CELL), int(b[0] / CELL), int((a[0] + b[0]) / 2 / CELL)}:
            for cy in {int(a[1] / CELL), int(b[1] / CELL), int((a[1] + b[1]) / 2 / CELL)}: grid[(cx, cy)].append((wi, si))

def near(pt, radius):
    px, py = xy(pt); cx, cy = int(pt[0] / CELL), int(pt[1] / CELL); seen = set(); out = []
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for wi, si in grid.get((cx + dx, cy + dy), []):
                if (wi, si) in seen: continue
                seen.add((wi, si)); a = xy(ways[wi]["c"][si]); b = xy(ways[wi]["c"][si + 1])
                vx, vy = b[0] - a[0], b[1] - a[1]; L2 = vx * vx + vy * vy or 1e-9
                t = max(0, min(1, ((px - a[0]) * vx + (py - a[1]) * vy) / L2)); d = math.hypot(px - a[0] - t * vx, py - a[1] - t * vy)
                if d <= radius: out.append((d, wi, si))
    return sorted(out)

def point_back(shape, idx, dist=25):
    j = idx; acc = 0
    while j > 0 and acc < dist: acc += hav(shape[j - 1], shape[j]); j -= 1
    return shape[j]
def point_fwd(shape, idx, dist=25):
    j = idx; acc = 0
    while j < len(shape) - 1 and acc < dist: acc += hav(shape[j], shape[j + 1]); j += 1
    return shape[j]

TURN = {9: "R", 10: "R", 11: "R", 12: "U", 13: "U", 14: "L", 15: "L", 16: "L"}
report = []; rows = []; flags_total = defaultdict(int); firsts = []; warms = []; reroutes = []
for ro in res.get("routes", []):
    rid = ro["id"]; meta = routes_in.get(rid, {}); flags = []
    row = {"id": rid, "kind": ro["kind"], "ok": ro["ok"]}
    if not ro["ok"]: row["error"] = ro.get("error"); rows.append(row); flags_total["route_failed"] += 1; continue
    r = ro["route"]; shape = decode(r["shape"]); man = r["maneuvers"]
    firsts.append(ro["first_ms"]); warms += ro["warm_ms"]; reroutes += ro.get("reroute_ms", [])
    straight = hav(meta["from_ll"], meta["to_ll"]); km = r["length_km"]
    row.update({"from": meta.get("from"), "to": meta.get("to"), "km": round(km, 2), "min": round(r["time_s"] / 60, 1), "straight_km": round(straight / 1000, 2),
                "maneuvers": len(man), "first_ms": round(ro["first_ms"], 1), "warm_med_ms": round(statistics.median(ro["warm_ms"]), 1), "lang_reported": r["language"]})
    if not (0.95 * straight / 1000 <= km <= 3.0 * straight / 1000 + 0.5): flags.append(f"length {km:.2f} km vs straight {straight/1000:.2f} km implausible")
    s0, s1 = hav(shape[0], meta["from_ll"]), hav(shape[-1], meta["to_ll"]); row["snap_start_m"] = round(s0); row["snap_end_m"] = round(s1)
    if s0 > 300 or s1 > 300: flags.append(f"endpoint snap far (start {s0:.0f} m, end {s1:.0f} m)")
    if not man or man[0]["type"] not in (1, 2, 3) or man[-1]["type"] not in (4, 5, 6): flags.append("first/last maneuver types are not start/destination")
    tm = tc = nm = nmc = rb = rbc = 0; turn_bad = []; name_bad = []; rb_bad = []; uturns = 0; rbn = 0
    for m in man:
        i = m["begin_idx"]
        if 0 < i < len(shape) - 1 and m["type"] in TURN:
            d = angdiff(brg(shape[i], point_fwd(shape, i)), brg(point_back(shape, i), shape[i]))
            tm += 1; k = TURN[m["type"]]
            ok = (k == "R" and d > 5) or (k == "L" and d < -5) or (k == "U" and abs(d) > 120)
            if k == "U": uturns += 1
            if ok: tc += 1
            else: turn_bad.append(f"idx{i} type{m['type']} angle{d:.0f}")
        names = [n for n in (m["street_names"] or [])]
        if names and 0 <= i < len(shape):
            nm += 1; cand = set()
            for d_, wi, si in near(shape[i], 50): cand |= ways[wi]["names"]
            # the maneuver names the street AFTER the point; also look a little ahead on the shape
            for d_, wi, si in near(point_fwd(shape, i, 40), 30): cand |= ways[wi]["names"]
            if any(norm(n) in cand for n in names): nmc += 1
            else: name_bad.append(f"idx{i}: {names}")
        if m["type"] in (26, 27) and 0 <= i < len(shape):
            rbn += 1; rb += 1
            if any(ways[wi]["rb"] for d_, wi, si in near(shape[i], 40)): rbc += 1
            else: rb_bad.append(f"idx{i} type{m['type']}")
    ow_bad = 0; ow_m = 0.0
    for a, b in zip(shape[::2], shape[2::2]):
        mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2); cands = near(mid, 12)
        if not cands: continue
        tb = brg(a, b); sides = []
        for d_, wi, si in cands:
            wb = brg(ways[wi]["c"][si], ways[wi]["c"][si + 1]); al = abs(angdiff(tb, wb))
            sides.append((ways[wi]["oneway"], al))
        if any((not ow and (al < 45 or al > 135)) for ow, al in sides): continue            # a two-way road fits
        if any(ow and al < 60 for ow, al in sides): continue                                # a oneway road in our direction fits
        if all(ow and al > 120 for ow, al in sides): ow_bad += 1; ow_m += hav(a, b)
    row.update({"turns_checked": tm, "turns_geometry_ok": tc, "street_names_checked": nm, "street_names_in_osm": nmc, "roundabout_maneuvers": rb,
                "roundabout_on_osm_roundabout": rbc, "uturn_maneuvers": uturns, "oneway_violations": ow_bad, "oneway_violation_m": round(ow_m)})
    if turn_bad: flags.append(f"turn direction disagrees with geometry: {turn_bad[:5]}")
    if name_bad: flags.append(f"street names not found near the maneuver in OSM ({len(name_bad)}/{nm}): {name_bad[:4]}")
    if rb_bad: flags.append(f"roundabout maneuvers not on a junction=roundabout way: {rb_bad[:4]}")
    if ow_bad: flags.append(f"{ow_bad} shape segments ({ow_m:.0f} m) run against a oneway way")
    row["flags"] = flags
    for f_ in flags: flags_total[f_.split(" (")[0].split(":")[0]] += 1
    rows.append(row)

# language fallback: compare maneuver texts of the same route in en-US and fa-IR
lang = []
byid = {x["id"]: x for x in res.get("routes", []) if x.get("ok")}
for rid in byid:
    if rid.endswith("-fa-IR"):
        en = byid.get(rid[:-6] + "-en-US")
        if en:
            fa_t = [m["instruction"] for m in byid[rid]["route"]["maneuvers"]]; en_t = [m["instruction"] for m in en["route"]["maneuvers"]]
            lang.append({"id": rid[:-6], "same_text_as_en": fa_t == en_t, "same_shape": byid[rid]["route"]["shape"] == en["route"]["shape"],
                         "reported_language": byid[rid]["route"]["language"], "fa_sample": fa_t[:3], "en_sample": en_t[:3]})

def pct(xs, p): xs = sorted(xs); return round(xs[min(len(xs) - 1, int(len(xs) * p))], 1) if xs else None
summary = {"engine": res.get("engine"), "device": res.get("device"), "engine_init_ms": res.get("engine_init_ms"), "graph_bytes": res.get("graph_bytes"),
           "graph_copy_ms": res.get("graph_copy_ms"), "open_error": res.get("open_error"),
           "mem": {k: res.get(k) for k in ("mem_start", "mem_after_copy", "mem_after_init", "mem_end")},
           "timing_ms": {"first_route_median": pct(firsts, .5), "first_route_p95": pct(firsts, .95), "warm_median": pct(warms, .5), "warm_p95": pct(warms, .95),
                         "reroute_median": pct(reroutes, .5), "reroute_p95": pct(reroutes, .95), "n_routes": len(firsts)},
           "routes": rows, "language": lang, "flag_counts": dict(flags_total)}
pre = sys.argv[4]; json.dump(summary, open(pre + ".json", "w"), ensure_ascii=False, indent=1)
L = [f"# Route verification: {res.get('engine')}", "", f"Device: {json.dumps(res.get('device'), ensure_ascii=False)}", f"Engine init: {res.get('engine_init_ms')} ms; open error: {res.get('open_error')}",
     f"Routes ok: {sum(1 for r in rows if r['ok'])}/{len(rows)}; timings (ms): {json.dumps(summary['timing_ms'])}", f"Memory (kB): {json.dumps(summary['mem'])}", "",
     "| route | kind | km | min | maneuvers | first ms | warm ms | turns ok | names in OSM | roundabouts ok | oneway viol. | flags |", "|---|---|---|---|---|---|---|---|---|---|---|---|"]
for r in rows:
    if not r["ok"]: L.append(f"| {r['id']} | {r['kind']} | FAILED: {r.get('error')} | | | | | | | | | |"); continue
    L.append(f"| {r['id']} | {r['kind']} | {r['km']} | {r['min']} | {r['maneuvers']} | {r['first_ms']} | {r['warm_med_ms']} | {r['turns_geometry_ok']}/{r['turns_checked']} | {r['street_names_in_osm']}/{r['street_names_checked']} | {r['roundabout_on_osm_roundabout']}/{r['roundabout_maneuvers']} | {r['oneway_violations']} | {len(r['flags'])} |")
L += ["", "## Findings per route"]
for r in rows:
    if r["ok"] and r["flags"]: L += [f"- **{r['id']}** ({r.get('from')} -> {r.get('to')})"] + [f"  - {x}" for x in r["flags"]]
L += ["", "## Narration language (en-US vs fa-IR for the same route)"] + [f"- {x['id']}: reported `{x['reported_language']}`, same text as en-US: {x['same_text_as_en']}, same geometry: {x['same_shape']}; fa sample: {x['fa_sample']}" for x in lang]
open(pre + ".md", "w", encoding="utf-8").write("\n".join(L) + "\n"); print("\n".join(L[:12]))
