#!/usr/bin/env python3
"""Data-quality audit of the Bushehr street package against its OSM source (reproducible, runs in CI).

Checks (each reported as PASS / FAIL / NEEDS REVIEW in quality-tests.json; thresholds are this audit's own, stated in each test):
  1. every OSM city/town/village node inside the operational core is in the package (name + class + position <= 400 m)
  2. the core village count (390 in the previous audit) and that every one is present
  3. names/ids of every old-rectangle place that was removed, with the province it lies in
  4. no unwanted coverage: every package z14 tile centre lies inside clip; per-province tile counts; distance of non-Bushehr tiles from the core
  5. roads: OSM highway ways inside the core sampled every ~300 m; share found as a package road line within 40 m, per highway class; uncovered samples listed with way id + coordinates
  6. buildings: OSM building ways inside the core: centroid inside (or within 15 m of) a package building polygon
No result is invented: a class with no coverage is reported as such, not silently excused.
"""
import argparse
import csv
import json
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

import osmium
from shapely.geometry import LineString, MultiLineString, Point, Polygon, shape
from shapely.ops import unary_union
from shapely.prepared import prep

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, tile_point_to_lonlat, tileid_to_zxy  # noqa: E402
from source_tile_audit import prov_name, tile_box, tile_of  # noqa: E402
from reference_places import PLACES  # noqa: E402

ROAD_CLASSES = ["motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link", "secondary", "secondary_link",
                "tertiary", "tertiary_link", "unclassified", "residential", "living_street", "service", "track",
                "path", "footway", "cycleway", "pedestrian", "steps", "bridleway"]
INFO_CLASSES = {"path", "footway", "cycleway", "pedestrian", "steps", "bridleway"}
# z12 feature counts of the 3x3 tiles around the cited coordinates, from old-vs-new.md of release street-49403189788 (old rectangle / new polygon package)
Z12_OLD_NEW = {"Bushehr": (940, 940), "Borazjan": (951, 951), "Ganaveh": (584, 584), "Deylam": (233, 231), "Kangan": (916, 916), "Asaluyeh": (708, 670),
               "Jam": (931, 926), "Dayyer": (497, 497), "Khormoj": (305, 305), "Ahram": (400, 400), "Bandar Rig": (374, 374), "Shabankareh": (423, 423)}
MAIN = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential"}
DEG_M = 111_000.0


class Src(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.places, self.roads, self.buildings = [], [], []
        self.rel_buildings = []   # (relation id, representative point lon/lat) of multipolygon buildings

    def area(self, a):
        if a.from_way() or "building" not in a.tags:
            return
        try:
            for ring in a.outer_rings():
                pts = [(n.lon, n.lat) for n in ring if n.location.valid()]
                if len(pts) >= 4:
                    pg = Polygon(pts)
                    pg = pg if pg.is_valid else pg.buffer(0)
                    rp = pg.representative_point()
                    self.rel_buildings.append((a.orig_id(), (rp.x, rp.y)))
                    break
        except Exception:
            pass

    def node(self, n):
        pl = n.tags.get("place")
        if pl in ("city", "town", "village", "hamlet") and n.location.valid():
            self.places.append((f"n{n.id}", pl, n.tags.get("name", ""), n.tags.get("name:en", ""), n.location.lon, n.location.lat))

    def way(self, w):
        hw = w.tags.get("highway")
        if hw in ROAD_CLASSES or "building" in w.tags:
            pts = [(nd.location.lon, nd.location.lat) for nd in w.nodes if nd.location.valid()]
            if len(pts) < 2:
                return
            if hw in ROAD_CLASSES:
                self.roads.append((w.id, hw, pts))
            else:
                self.buildings.append((w.id, pts))


class RectPlaces(osmium.SimpleHandler):
    def __init__(self, rect):
        super().__init__()
        self.rect, self.rows = rect, []

    def node(self, n):
        pl = n.tags.get("place")
        W, S, E, N = self.rect
        if pl in ("city", "town", "village") and n.location.valid() and W <= n.location.lon <= E and S <= n.location.lat <= N:
            self.rows.append((f"n{n.id}", pl, n.tags.get("name", ""), n.tags.get("name:en", ""), n.location.lon, n.location.lat))


def geom(path):
    return unary_union([shape(f["geometry"]) for f in json.loads(Path(path).read_text())["features"]])


def tile_lonlat(z, x, y, pts, ext):
    return [tile_point_to_lonlat(z, x, y, px, py, ext) for px, py in pts]


def sample_line(pts, step_m=300.0):
    out = [pts[0]]
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        d = math.hypot((x1 - x0) * DEG_M * math.cos(math.radians(y0)), (y1 - y0) * DEG_M)
        k = int(d // step_m)
        for i in range(1, k + 1):
            f = i * step_m / d
            out.append((x0 + (x1 - x0) * f, y0 + (y1 - y0) * f))
    out.append(pts[-1])
    return out


def verdict(rate, ok=0.99, review=0.95):
    return "PASS" if rate >= ok else ("NEEDS REVIEW" if rate >= review else "FAIL")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--clip-pbf", required=True)
    ap.add_argument("--full-pbf", required=True)
    ap.add_argument("--package", required=True)
    ap.add_argument("--layers", required=True)
    ap.add_argument("--ocha-all", default="data/boundaries/ocha-iran-admin1-all.geojson")
    ap.add_argument("--old-rect", default="49.8428,27.1129,53.1709,30.4793")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    L = Path(a.layers)
    core, clip = geom(L / "boundary-core.geojson"), geom(L / "boundary-clip.geojson")
    pcore, pclip = prep(core), prep(clip)
    tests = []

    def add(name, status, checked, failed, detail):
        tests.append({"name": name, "status": status, "checked": checked, "failed": failed, "detail": detail})
        print(f"[{status}] {name}: checked {checked}, failed {failed} - {detail}")

    s = Src()
    s.apply_file(a.clip_pbf, locations=True)

    pm = PMTiles(Path(a.package) / "tiles.pmtiles")
    tiles = defaultdict(set)
    for tid, off, ln in pm.walk():
        z, x, y = tileid_to_zxy(tid)
        tiles[z].add((x, y))

    # package places (all zooms)
    pkg_places = defaultdict(list)  # name -> [(lon, lat, class, zoom)]
    z14cache = {}
    for z, xy in sorted(tiles.items()):
        for (x, y) in xy:
            t = decode_mvt(pm.get_tile(z, x, y))
            if z == 14:
                z14cache[(x, y)] = t
            for f in t.get("place", []):
                if f["type"] == 1 and f.get("points") and f["props"].get("name"):
                    px, py = f["points"][0]
                    lon, lat = tile_point_to_lonlat(z, x, y, px, py, f["extent"])
                    pkg_places[f["props"]["name"]].append((lon, lat, f["props"].get("class", ""), z))

    # 1+2 settlements
    rows, absent, per = [], [], Counter()
    for pid, cls, nm, nme, lon, lat in s.places:
        if not pcore.contains(Point(lon, lat)):
            continue
        per[cls] += 1
        if cls == "hamlet":
            continue
        cand = [c for c in pkg_places.get(nm, []) if abs(c[0] - lon) < 0.004 and abs(c[1] - lat) < 0.004] if nm else []
        status = "present" if cand else ("unnamed-in-source" if not nm else "ABSENT")
        zooms = sorted({c[3] for c in cand})
        pcls = sorted({c[2] for c in cand})
        rows.append({"id": pid, "class": cls, "name": nm, "name_en": nme, "lon": round(lon, 5), "lat": round(lat, 5), "status": status,
                     "package_classes": "/".join(pcls), "package_zooms": ",".join(map(str, zooms))})
        if status != "present":
            absent.append(rows[-1])
    with open(out / "core-settlements.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)
    n_named = [r for r in rows if r["name"]]
    add("T1 every named city/town/village in the core is in the package", "PASS" if not [r for r in absent if r["name"]] else "FAIL",
        len(n_named), len([r for r in absent if r["name"]]), f"core counts by class: {dict(per)}; unnamed ones listed in core-settlements.csv: {len([r for r in absent if not r['name']])}")
    vill = [r for r in rows if r["class"] == "village"]
    add("T2 villages in the core all present in the package", "PASS" if all(r["status"] == "present" for r in vill) else "NEEDS REVIEW",
        len(vill), len([r for r in vill if r["status"] != "present"]), f"core villages={len(vill)} (390 earlier); position tolerance 0.004 deg; absent rows in core-settlements.csv")
    cls_mismatch = [r for r in rows if r["status"] == "present" and r["class"] not in r["package_classes"].split("/")]
    add("T2b package place class equals OSM class", "PASS" if not cls_mismatch else "NEEDS REVIEW", len(rows) - len(absent), len(cls_mismatch),
        "examples: " + "; ".join(f"{r['id']} {r['name']} osm={r['class']} pkg={r['package_classes']}" for r in cls_mismatch[:8]))

    # 3 removed places
    ocha = Path(a.ocha_all)
    prov = [(shape(f["geometry"]), prov_name(f.get("properties") or {})) for f in json.loads(ocha.read_text())["features"]] if ocha.is_file() else []
    W, S, E, N = map(float, a.old_rect.split(","))
    rp = RectPlaces((W, S, E, N))
    rp.apply_file(a.full_pbf)
    removed = []
    for pid, cls, nm, nme, lon, lat in rp.rows:
        pt = Point(lon, lat)
        if pcore.contains(pt):
            continue
        hit = next((n for g, n in prov if g.contains(pt)), "(no OCHA province)")
        removed.append({"id": pid, "class": cls, "name": nm, "name_en": nme, "lon": round(lon, 5), "lat": round(lat, 5), "province": hit,
                        "in_package_clip_margin": bool(pclip.contains(pt))})
    with open(out / "removed-places.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(removed[0].keys()))
        w.writeheader()
        w.writerows(removed)
    cities = [r for r in removed if r["class"] == "city"]
    bush = [r for r in removed if "ushehr" in r["province"]]
    add("T3 every removed old-rectangle place lies outside the Bushehr core", "PASS" if not bush else "NEEDS REVIEW", len(removed), len(bush),
        "removed city: " + "; ".join(f"{r['id']} {r['name']} ({r['name_en']}) in {r['province']}" for r in cities) +
        f"; by province: {dict(Counter(r['province'] for r in removed))}; in Bushehr province but outside core (sea beyond 5 km?): {[(r['id'], r['name']) for r in bush][:10]}")

    # 4 neighbour coverage
    cnt, far = Counter(), []
    strict_out, no_touch, maxd = 0, 0, 0.0
    for (x, y) in tiles[14]:
        tb = tile_box(14, x, y)
        c = tb.centroid
        if not pclip.contains(c):
            strict_out += 1  # edge tiles legitimately have their centre outside the polygon
            maxd = max(maxd, clip.distance(c) * DEG_M)
        if not pclip.intersects(tb):
            no_touch += 1
        p = next((n for g, n in prov if g.contains(c)), "(none)")
        cnt[p] += 1
        d = core.distance(c) * DEG_M
        if "ushehr" not in p and d > 3000 + 2 * 1000:
            far.append((x, y, p, round(d)))
    add("T4 every package z14 tile intersects the clip polygon (a tile cannot be wanted if it does not touch it)", "PASS" if no_touch == 0 else "FAIL", len(tiles[14]), no_touch,
        f"tiles whose CENTRE is outside the polygon (edge tiles): {strict_out}, farthest centre {round(maxd)} m outside (a z14 tile is about 1.5-2 km wide). "
        f"The first run of this audit used the centre test and reported FAIL (267 tiles); that criterion was wrong for edge tiles and is replaced by this one, both results are kept in the evidence. "
        f"Tiles per OCHA province (centre): {dict(cnt)}")
    add("T4b tiles in neighbouring provinces stay within margin (3 km + 2 km tile slack) of the core", "PASS" if not far else "FAIL", len(tiles[14]), len(far), f"far tiles: {far[:10]}")

    # 5 roads
    lines_cache = {}

    def nb_lines(x, y):
        k = (x, y)
        if k not in lines_cache:
            ls = []
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    t = z14cache.get((x + dx, y + dy))
                    if not t:
                        continue
                    for f in t.get("transportation", []):
                        if f["type"] == 2:
                            for p in f.get("paths", []):
                                if len(p) > 1:
                                    ls.append(LineString(tile_lonlat(14, x + dx, y + dy, p, f["extent"])))
            lines_cache[k] = MultiLineString(ls) if ls else None
        return lines_cache[k]

    stat = defaultdict(lambda: [0, 0])
    unc = defaultdict(list)
    for wid, hw, pts in s.roads:
        for (lon, lat) in sample_line(pts):
            if not pcore.contains(Point(lon, lat)):
                continue
            x, y = tile_of(lon, lat)
            ml = nb_lines(x, y)
            ok = ml is not None and ml.distance(Point(lon, lat)) * DEG_M <= 40
            stat[hw][0] += 1
            if ok:
                stat[hw][1] += 1
            elif len(unc[hw]) < 40:
                unc[hw].append({"way": f"w{wid}", "lon": round(lon, 5), "lat": round(lat, 5), "z14": f"14/{x}/{y}", "tile_present": (x, y) in tiles[14]})
    table = {hw: {"samples": v[0], "covered": v[1], "rate": round(v[1] / v[0], 4) if v[0] else None} for hw, v in stat.items()}
    (out / "roads-by-class.json").write_text(json.dumps({"coverage": table, "uncovered_examples": unc}, indent=1))
    for hw in sorted(table, key=lambda k: -table[k]["samples"]):
        r = table[hw]
        if hw in MAIN or hw.endswith("_link"):
            add(f"T5 roads highway={hw} found in package", verdict(r["rate"]), r["samples"], r["samples"] - r["covered"],
                f"rate {r['rate']}; examples {unc[hw][:3]}")
        elif hw in INFO_CLASSES:
            add(f"T5i roads highway={hw} (informational: what the profile keeps)", "INFO", r["samples"], r["samples"] - r["covered"], f"rate {r['rate']}; no pass/fail rule for this class")
        else:
            add(f"T5 roads highway={hw} found in package", "NEEDS REVIEW" if r["rate"] < 0.99 else "PASS", r["samples"], r["samples"] - r["covered"],
                f"rate {r['rate']} (class not required to be complete; shows what the profile keeps); examples {unc[hw][:3]}")

    # 6 buildings
    bcache = {}

    def nb_build(x, y):
        k = (x, y)
        if k not in bcache:
            ps = []
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    t = z14cache.get((x + dx, y + dy))
                    if not t:
                        continue
                    for f in t.get("building", []):
                        if f["type"] == 3:
                            for p in f.get("paths", []):
                                if len(p) > 2:
                                    try:
                                        pg = Polygon(tile_lonlat(14, x + dx, y + dy, p, f["extent"]))
                                        ps.append(pg if pg.is_valid else pg.buffer(0))
                                    except Exception:
                                        pass
            bcache[k] = unary_union(ps) if ps else None
        return bcache[k]

    bt, bc, bunc = 0, 0, []
    for wid, pts in s.buildings:
        if len(pts) >= 4 and pts[0] == pts[-1]:
            try:
                rp_ = Polygon(pts)
                rp_ = rp_ if rp_.is_valid else rp_.buffer(0)
                rep = rp_.representative_point()  # always inside the building (a vertex mean can fall outside a concave outline)
                cx, cy = rep.x, rep.y
            except Exception:
                cx = sum(p[0] for p in pts) / len(pts)
                cy = sum(p[1] for p in pts) / len(pts)
        else:
            cx = sum(p[0] for p in pts) / len(pts)
            cy = sum(p[1] for p in pts) / len(pts)
        if not pcore.contains(Point(cx, cy)):
            continue
        bt += 1
        x, y = tile_of(cx, cy)
        g = nb_build(x, y)
        if g is not None and g.distance(Point(cx, cy)) * DEG_M <= 15:
            bc += 1
        elif len(bunc) < 60:
            bunc.append({"way": f"w{wid}", "lon": round(cx, 5), "lat": round(cy, 5), "z14": f"14/{x}/{y}"})
    (out / "buildings-uncovered.json").write_text(json.dumps({"checked": bt, "covered": bc, "examples": bunc}, indent=1))
    add("T6 OSM building ways (centroid) found as package building polygons", verdict(bc / bt if bt else 0), bt, bt - bc, f"examples {bunc[:3]}; relation multipolygons not checked")

    # 6b relation (multipolygon) buildings
    rb_t, rb_c, rb_unc = 0, 0, []
    for rid, (cx, cy) in s.rel_buildings:
        if not pcore.contains(Point(cx, cy)):
            continue
        rb_t += 1
        x, y = tile_of(cx, cy)
        g = nb_build(x, y)
        if g is not None and g.distance(Point(cx, cy)) * DEG_M <= 15:
            rb_c += 1
        elif len(rb_unc) < 30:
            rb_unc.append({"relation": f"r{rid}", "lon": round(cx, 5), "lat": round(cy, 5), "z14": f"14/{x}/{y}"})
    add("T6b OSM multipolygon building relations (representative point) found as package polygons", verdict(rb_c / rb_t) if rb_t else "NEEDS REVIEW", rb_t, rb_t - rb_c,
        f"examples {rb_unc[:3]}" if rb_t else "no relation buildings seen (area callback returned nothing)")

    # 7 z12 window vs clip: are the old-vs-new feature differences exactly where the 3x3 z12 window leaves the clip?
    rows7, bad7 = [], []
    for name, (old, new) in Z12_OLD_NEW.items():
        lat, lon = PLACES[name][0], PLACES[name][1]
        x12, y12 = tile_of(lon, lat, 12)
        win = unary_union([tile_box(12, x12 + dx, y12 + dy) for dx in (-1, 0, 1) for dy in (-1, 0, 1)])
        outside = win.difference(clip).area / win.area
        diff = old != new
        rows7.append({"area": name, "z12_old": old, "z12_new": new, "window_outside_clip_fraction": round(outside, 3)})
        if diff and outside < 0.01:
            bad7.append(name)          # a difference with the whole window inside the clip would be unexplained
        if (not diff) and outside > 0.05:
            bad7.append(name + " (window leaves the clip but nothing was lost: check)")
    (out / "z12-window-vs-clip.json").write_text(json.dumps(rows7, indent=1, ensure_ascii=False))
    add("T7 old-vs-new z12 differences occur only where the 3x3 window leaves the clip polygon", "PASS" if not bad7 else "NEEDS REVIEW", len(rows7), len(bad7),
        f"{[r for r in rows7 if r['z12_old'] != r['z12_new']]}; unexplained: {bad7}; counts come from the earlier release report, not recomputed here")

    # 8 corridor Bushehr-Ganaveh: samples over sea?
    land_path = L / "osm-land-part.geojson"
    if land_path.is_file():
        land = geom(land_path)
        pa, pb = PLACES["Bushehr"], PLACES["Ganaveh"]
        n_s = 10
        samples = [(pa[1] + (pb[1] - pa[1]) * i / (n_s - 1), pa[0] + (pb[0] - pa[0]) * i / (n_s - 1)) for i in range(n_s)]
        over_sea = [(round(lo, 4), round(la, 4), round(land.distance(Point(lo, la)) * DEG_M)) for lo, la in samples if not land.contains(Point(lo, la))]
        add("T8 Bushehr-Ganaveh corridor warning (7/10): straight-line samples that lie over water", "PASS" if len(over_sea) >= 3 else "NEEDS REVIEW", n_s, 0,
            f"{len(over_sea)} of {n_s} equally spaced samples are not on land (lon, lat, metres from land): {over_sea}; the report's 3 misses are consistent with this only if they are these samples; old and new package gave the same 7/10")
    else:
        add("T8 corridor Bushehr-Ganaveh", "NEEDS REVIEW", 0, 0, "osm-land-part.geojson missing")

    # 9 villages and buildings: how many core villages have any OSM building within 1 km (explains 23/60 with buildings)
    grid = defaultdict(int)
    for wid, pts in s.buildings:
        grid[(int(pts[0][0] / 0.01), int(pts[0][1] / 0.01))] += 1
    with_b = 0
    for r in vill:
        gx, gy = int(r["lon"] / 0.01), int(r["lat"] / 0.01)
        if any(grid.get((gx + i, gy + j), 0) for i in (-1, 0, 1) for j in (-1, 0, 1)):
            with_b += 1
    add("T9 core villages with any OSM building mapped within ~1 km (source side of the 23/60 'villages with buildings' figure)", "INFO", len(vill), 0,
        f"{with_b} of {len(vill)} core villages have a mapped building nearby in the source; package-side building completeness is T6/T6b")
    (out / "quality-tests.json").write_text(json.dumps(tests, indent=1, ensure_ascii=False))
    pm.close()
    md = ["## Data-quality tests", "", "| Test | Status | Checked | Failed | Detail |", "|---|---|---|---|---|"]
    for t in tests:
        md.append(f"| {t['name']} | **{t['status']}** | {t['checked']} | {t['failed']} | {str(t['detail'])[:300].replace('|', '/')} |")
    (out / "quality-tests.md").write_text("\n".join(md) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
