#!/usr/bin/env python3
"""R1: pick test routes from REAL OSM features of the extract. No hand-written coordinates, no invented names.

Reads `osmium export` geojsonseq of the extract (named POIs) and writes routes.json:
 - poi-pairs between named hospitals/universities/aerodromes/stations/etc. >= 1.5 km apart
 - roundabout-pairs: two named POIs on opposite sides (angle > 150 deg) of a real junction=roundabout, 0.8-3 km away
 - uturn-probe: an origin heading opposite to the destination (Valhalla `heading`), to see what the engine does
Each request is emitted in en-US and fa-IR so the language fallback is measured, not assumed.
"""
import json, math, sys

def centroid(geom):
    t, c = geom["type"], geom["coordinates"]
    if t == "Point": return c[0], c[1]
    pts = c if t == "LineString" else c[0] if t == "Polygon" else None
    if not pts: return None
    return sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts)

def hav(a, b):
    R = 6371000.0; la1, la2 = math.radians(a[1]), math.radians(b[1])
    dl = math.radians(b[0] - a[0]); dp = la2 - la1
    h = math.sin(dp / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin(dl / 2) ** 2
    return 2 * R * math.asin(math.sqrt(h))

def bearing(a, b):
    la1, la2 = math.radians(a[1]), math.radians(b[1]); dl = math.radians(b[0] - a[0])
    y = math.sin(dl) * math.cos(la2); x = math.cos(la1) * math.sin(la2) - math.sin(la1) * math.cos(la2) * math.cos(dl)
    return (math.degrees(math.atan2(y, x)) + 360) % 360

CATS = [("amenity", {"hospital", "university", "college", "bus_station", "fuel", "police", "fire_station", "townhall"}),
        ("aeroway", {"aerodrome", "terminal"}), ("railway", {"station"}), ("tourism", {"hotel", "museum"})]
pois, rbs = [], []
for line in open(sys.argv[1], encoding="utf-8"):
    line = line.strip().lstrip("\x1e")
    if not line: continue
    f = json.loads(line); p = f.get("properties", {}); g = f.get("geometry")
    if not g: continue
    c = centroid(g)
    if not c: continue
    if p.get("junction") in ("roundabout", "circular") and g["type"] in ("LineString", "Polygon"):
        rbs.append({"id": f.get("id"), "c": c}); continue
    name = p.get("name:fa") or p.get("name")
    if not name: continue
    for k, vals in CATS:
        if p.get(k) in vals:
            pois.append({"id": f.get("id") or "", "name": name, "kind": f"{k}={p[k]}", "c": c}); break

pois.sort(key=lambda x: str(x["id"]))
chosen = []
for p in pois:
    if all(hav(p["c"], q["c"]) > 1500 for q in chosen): chosen.append(p)
    if len(chosen) >= 9: break
routes = []
def add(rid, kind, a, b, extra=None):
    for lang in ("en-US", "fa-IR"):
        req = {"locations": [{"lat": a["c"][1], "lon": a["c"][0]}, {"lat": b["c"][1], "lon": b["c"][0]}],
               "costing": "auto", "directions_options": {"units": "kilometers", "language": lang}}
        if extra: req["locations"][0].update(extra)
        routes.append({"id": f"{rid}-{lang}", "kind": kind, "language": lang, "from": a["name"], "from_id": a["id"], "to": b["name"],
                       "to_id": b["id"], "from_ll": a["c"], "to_ll": b["c"], "straight_m": round(hav(a["c"], b["c"])), "request": req})
for i in range(len(chosen) - 1): add(f"poi{i+1}", "poi-pair", chosen[i], chosen[i + 1])
if len(chosen) > 2: add("poi-long", "poi-pair", chosen[0], chosen[-1])
# roundabout-pairs: only real junction=roundabout geometry from the extract
n_rb = 0
for rb in rbs:
    if n_rb >= 3: break
    near = [p for p in pois if 800 < hav(p["c"], rb["c"]) < 3000]
    best = None
    for a in near:
        for b in near:
            if a is b: continue
            d = abs(((bearing(rb["c"], a["c"]) - bearing(rb["c"], b["c"])) + 540) % 360 - 180)
            if d > 150 and (best is None or hav(a["c"], b["c"]) > best[0]): best = (hav(a["c"], b["c"]), a, b)  # opposite sides: bearings differ by ~180
    if best:
        n_rb += 1; add(f"rb{n_rb}", "roundabout-pair", best[1], best[2]); routes[-1]["roundabout_osm_id"] = rb["id"]; routes[-2]["roundabout_osm_id"] = rb["id"]
if len(chosen) > 3:
    a, b = chosen[1], chosen[3]
    add("uturn-probe", "uturn-probe", a, b, {"heading": (bearing(a["c"], b["c"]) + 180) % 360, "heading_tolerance": 20})
json.dump({"pois_chosen": [{k: v for k, v in p.items()} for p in chosen], "routes": routes, "roundabouts_in_extract": len(rbs)},
          open(sys.argv[2], "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print(f"POIs usable: {len(pois)}, chosen: {len(chosen)}, roundabout features: {len(rbs)}, routes (x2 languages): {len(routes)}")
for p in chosen: print(" -", p["kind"], p["id"], p["name"])
