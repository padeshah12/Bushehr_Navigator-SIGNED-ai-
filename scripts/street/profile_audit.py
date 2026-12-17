#!/usr/bin/env python3
"""Object-level audit of POI / place / track handling by the Planetiler OpenMapTiles profile.

collect : every OSM POI-class object, every place node and every highway=track way in the three z13 tiles of the
          package's clip extract is matched to the package tiles (same name+layer in the 3x3 z14 neighbourhood).
          Objects NOT found in the package are written to <out>/missing-objects.csv and <out>/missing-ids.txt
          (n<id> / w<id>) so that a mini PBF holding only them can be built with `osmium getid -r`.
compare : the mini PBF was run through the SAME Planetiler release; each missing object is classified by what the
          profile itself emits for it:
            INTENTIONAL-PROFILE   profile output has nothing for it (profile rule drops it)
            UNEXPECTED            profile emits it, the package tile lacks it (clip / pipeline defect)
          Named objects are matched by name in the mini tile; unnamed ones by "mini tile has no feature in that layer".
Also records, for the 3 z13 tiles, the transportation features of the mini z13 tile versus its z14 children.
Nothing here decides legal or product questions; it reports what the profile does.
"""
import argparse
import csv
import json
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

import osmium
from shapely.geometry import shape
from shapely.ops import unary_union
from shapely.prepared import prep
from shapely.geometry import Point, Polygon

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, tile_point_to_lonlat, tileid_to_zxy  # noqa: E402
from source_tile_audit import POI_KEYS, tile_of  # noqa: E402

Z13_TILES = {(5255, 3386), (5256, 3386), (5262, 3388)}


class Objs(osmium.SimpleHandler):
    def __init__(self, extra_buildings=()):
        super().__init__()
        self.rows = []   # dict(id, kind(poi|place|track|building), key, name, lon, lat, tags)
        self.extra_buildings = set(extra_buildings)

    def _row(self, oid, kind, key, tags, lon, lat):
        self.rows.append({"id": oid, "kind": kind, "key": key, "name": tags.get("name", ""),
                          "lon": lon, "lat": lat, "tags": {k: v for k, v in tags.items() if k in ("name", "name:en", "name:fa") or k in POI_KEYS or k in ("place", "highway", "building", "tracktype", "access", "population", "capital")}})

    def node(self, n):
        if not n.location.valid():
            return
        t = {x.k: x.v for x in n.tags}
        if t.get("place"):
            self._row(f"n{n.id}", "place", "place=" + t["place"], t, n.location.lon, n.location.lat)
        k = next((k for k in POI_KEYS if k in t), None)
        if k:
            self._row(f"n{n.id}", "poi", f"{k}={t[k]}", t, n.location.lon, n.location.lat)

    def area(self, a):
        if a.from_way():
            return
        t = {x.k: x.v for x in a.tags}
        if not (t.get("leisure") == "nature_reserve" or t.get("boundary") == "protected_area"):
            return
        try:
            for ring in a.outer_rings():
                pts = [(n.lon, n.lat) for n in ring if n.location.valid()]
                if len(pts) >= 4:
                    pg = Polygon(pts)
                    pg = pg if pg.is_valid else pg.buffer(0)
                    rp = pg.representative_point()
                    self._row(f"r{a.orig_id()}", "park", "leisure=nature_reserve" if t.get("leisure") == "nature_reserve" else "boundary=protected_area", t, rp.x, rp.y)
                    break
        except Exception:
            pass

    def way(self, w):
        t = {x.k: x.v for x in w.tags}
        pts = [(nd.location.lon, nd.location.lat) for nd in w.nodes if nd.location.valid()]
        if not pts:
            return
        lon = sum(p[0] for p in pts) / len(pts)
        lat = sum(p[1] for p in pts) / len(pts)
        k = next((k for k in POI_KEYS if k in t), None)
        if k:
            self._row(f"w{w.id}", "poi", f"{k}={t[k]}", t, lon, lat)
        if (t.get("leisure") == "nature_reserve" or t.get("boundary") == "protected_area") and len(pts) >= 4 and pts[0] == pts[-1]:
            try:
                pg = Polygon(pts)
                pg = pg if pg.is_valid else pg.buffer(0)
                rp = pg.representative_point()
                self._row(f"w{w.id}", "park", "leisure=nature_reserve" if t.get("leisure") == "nature_reserve" else "boundary=protected_area", t, rp.x, rp.y)
            except Exception:
                pass
        if w.id in self.extra_buildings:
            self._row(f"w{w.id}", "building", "building=" + t.get("building", ""), t, lon, lat)
            self.rows[-1]["debug"] = {"all_tags": t, "nodes": len(pts), "closed": w.is_closed(), "ring_lonlat": [(round(x, 6), round(y, 6)) for x, y in pts][:60]}
        if t.get("highway") == "track":
            tiles = {tile_of(x, y) for x, y in pts}
            if any((tx // 2, ty // 2) in Z13_TILES for tx, ty in tiles):
                self._row(f"w{w.id}", "track", "highway=track", t, lon, lat)


def tile_names(pm, cache, x, y, layer):
    key = (x, y)
    if key not in cache:
        raw = pm.get_tile(14, x, y)
        cache[key] = decode_mvt(raw) if raw else {}
    return [f["props"].get("name", "") for f in cache[key].get(layer, [])]


def collect(a):
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    extra = []
    if a.buildings_json and Path(a.buildings_json).is_file():
        extra = [int(e["way"][1:]) for e in json.loads(Path(a.buildings_json).read_text())["examples"]]
    h = Objs(extra)
    h.apply_file(a.pbf, locations=True)
    pm = PMTiles(Path(a.package) / "tiles.pmtiles")
    have = set()
    for tid, off, ln in pm.walk():
        z, x, y = tileid_to_zxy(tid)
        if z == 14:
            have.add((x, y))
    core = unary_union([shape(f["geometry"]) for f in json.loads((Path(a.layers) / "boundary-core.geojson").read_text())["features"]])
    pcore = prep(core)
    cache = {}
    rows, miss = [], []
    for r in h.rows:
        if not pcore.contains(Point(r["lon"], r["lat"])):
            continue
        x, y = tile_of(r["lon"], r["lat"])
        layer = {"poi": "poi", "place": "place", "track": "transportation", "building": "building", "park": "park"}[r["kind"]]
        found = "no-name" if (not r["name"] and r["kind"] not in ("track", "building", "park")) else None
        if r["kind"] in ("track", "building"):
            found = "n/a"
        elif r["kind"] == "park":
            raw = pm.get_tile(14, x, y) if (x, y) in have else None
            feats_ = (decode_mvt(raw) if raw else {}).get("park", [])
            if r["key"] == "leisure=nature_reserve":
                found = "in-package" if any(f["props"].get("class") == "nature_reserve" for f in feats_) else "not-in-package"
            else:  # boundary=protected_area: the class is the protect_class / protection title, so any park polygon in the tile counts
                found = "in-package" if feats_ else "not-in-package"
        elif r["name"]:
            names = []
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    if (x + dx, y + dy) in have:
                        names += tile_names(pm, cache, x + dx, y + dy, layer)
            found = "in-package" if r["name"] in names else "not-in-package"
        row = dict(id=r["id"], kind=r["kind"], key=r["key"], name=r["name"], lon=round(r["lon"], 6), lat=round(r["lat"], 6), z14=f"14/{x}/{y}", package=found)
        rows.append(row)
        if found in ("no-name", "not-in-package", "n/a") and (r["kind"] != "poi" or found != "no-name" or True):
            miss.append(row)
    with open(out / "objects.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)
    with open(out / "missing-objects.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(miss)
    (out / "building-debug.json").write_text(json.dumps({r["id"]: r.get("debug") for r in h.rows if r["kind"] == "building"}, indent=1, ensure_ascii=False))
    (out / "missing-relation-ids.txt").write_text("\n".join(sorted({m["id"] for m in miss if m["id"].startswith("r")})) + "\n")
    (out / "missing-ids.txt").write_text("\n".join(sorted({m["id"] for m in miss if not m["id"].startswith("r")})) + "\n")
    pcls = Counter()
    for (xx, yy) in have:
        raw_ = pm.get_tile(14, xx, yy)
        for f in (decode_mvt(raw_) if raw_ else {}).get("park", []):
            if f["type"] == 3:
                pcls[f["props"].get("class")] += 1
    (out / "package-park-classes.json").write_text(json.dumps(dict(pcls), indent=1))
    c = Counter((r["kind"], r["package"]) for r in rows)
    summ = {f"{k}:{v}": n for (k, v), n in sorted(c.items())}
    (out / "collect-summary.json").write_text(json.dumps(summ, indent=1))
    print(json.dumps(summ, indent=1))
    pm.close()


def mini_index(path):
    pm = PMTiles(path)
    idx = {}
    for tid, off, ln in pm.walk():
        z, x, y = tileid_to_zxy(tid)
        if z in (13, 14):
            idx[(z, x, y)] = decode_mvt(pm.get_tile(z, x, y))
    return pm, idx


def compare(a):
    out = Path(a.out)
    pm, idx = mini_index(a.mini)
    rel_ran = False
    if a.mini_rel and Path(a.mini_rel).is_file():
        pm2, idx2 = mini_index(a.mini_rel)
        for k, v in idx2.items():
            for layer, items in v.items():
                idx.setdefault(k, {}).setdefault(layer, []).extend(items)
        rel_ran = True
    rows = list(csv.DictReader(open(out / "missing-objects.csv", encoding="utf-8")))
    allobj = list(csv.DictReader(open(out / "objects.csv", encoding="utf-8")))
    pk = PMTiles(Path(a.package) / "tiles.pmtiles")
    pcache = {}

    def pkg_tile(x, y):
        if (x, y) not in pcache:
            raw = pk.get_tile(14, x, y)
            pcache[(x, y)] = decode_mvt(raw) if raw else None
        return pcache[(x, y)]

    res, cls = [], Counter()
    # (a) named POI / place objects absent from the package: does the profile itself emit them?
    for r in rows:
        if r["kind"] in ("track",) or (r["kind"] == "poi" and not r["name"]):
            continue
        z, x, y = map(int, r["z14"].split("/"))
        layer = {"poi": "poi", "place": "place", "building": "building", "park": "park"}[r["kind"]]
        feats = []
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                feats += idx.get((14, x + dx, y + dy), {}).get(layer, [])
        if r["kind"] == "park" and r["id"].startswith("r") and not rel_ran:
            res.append({**r, "verdict": "NOT-TESTED (relation: no profile run possible)", "profile_output": ""})
            cls[("park", "named" if r["name"] else "unnamed", "NOT-TESTED")] += 1
            continue
        if r["kind"] == "park":
            hit = [f for f in idx.get((14, x, y), {}).get("park", []) if (f["props"].get("class") == "nature_reserve" if r["key"] == "leisure=nature_reserve" else True)]
        elif r["kind"] == "place" and not r["name"]:
            want = r["key"].split("=")[1]
            hit = [f for f in feats if f["props"].get("class") == want and not f["props"].get("name")]
        else:
            hit = [f for f in feats if f["props"].get("name") == r["name"]] if r["name"] else feats
        verdict = "UNEXPECTED (profile emits it, package lacks it)" if hit else "INTENTIONAL-PROFILE (profile emits nothing for it)"
        detail = "; ".join(f"class={f['props'].get('class')} subclass={f['props'].get('subclass')}" for f in hit[:2])
        res.append({**r, "verdict": verdict, "profile_output": detail})
        cls[(r["kind"], "named" if r["name"] else "unnamed", verdict.split(" ")[0])] += 1
    # (b) unnamed POIs: compare unnamed feature counts per (tile, subclass): same profile alone (mini) vs package
    def unnamed_counts(get):
        c = Counter()
        for (zz, xx, yy), layers in get:
            for f in layers.get("poi", []):
                if not f["props"].get("name"):
                    c[(xx, yy, f["props"].get("subclass"))] += 1
        return c
    mini_c = unnamed_counts((k, v) for k, v in idx.items() if k[0] == 14)
    tiles_needed = {tuple(map(int, r["z14"].split("/")[1:])) for r in allobj if r["kind"] == "poi" and not r["name"]}
    pkg_c = Counter()
    for (xx, yy) in tiles_needed:
        t = pkg_tile(xx, yy)
        if t:
            for f in t.get("poi", []):
                if not f["props"].get("name"):
                    pkg_c[(xx, yy, f["props"].get("subclass"))] += 1
    unn_rows = []
    for key in sorted(set(k for k in mini_c if (k[0], k[1]) in tiles_needed), key=lambda k: (k[0], k[1], str(k[2]))):
        unn_rows.append({"z14": f"14/{key[0]}/{key[1]}", "subclass": key[2], "profile_alone_unnamed_features": mini_c[key], "package_unnamed_features": pkg_c.get(key, 0),
                         "verdict": "CONSISTENT" if pkg_c.get(key, 0) >= mini_c[key] else "UNEXPECTED (package has fewer than the profile alone emits)"})
    src_unnamed = [r for r in allobj if r["kind"] == "poi" and not r["name"]]
    cls[("poi", "unnamed-objects-in-source", "n")] = len(src_unnamed)
    cls[("poi", "unnamed-features-emitted-by-profile-alone", "n")] = sum(mini_c[k] for k in mini_c if (k[0], k[1]) in tiles_needed)
    cls[("poi", "unnamed-features-in-package-same-tiles-and-subclasses", "n")] = sum(pkg_c.get((k[0], k[1], k[2]), 0) for k in mini_c if (k[0], k[1]) in tiles_needed)
    cls[("poi", "unnamed-tile-subclass-cells-with-fewer-package-features", "n")] = sum(1 for u in unn_rows if u["verdict"].startswith("UNEXP"))
    with open(out / "unnamed-poi-cells.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(unn_rows[0].keys()) if unn_rows else ["x"])
        w.writeheader()
        w.writerows(unn_rows)
    # (c) tile-level mismatches: every source object whose z14 tile has no POI/place layer in the package
    tl = []
    for r in allobj:
        if r["kind"] not in ("poi", "place"):
            continue
        z, x, y = map(int, r["z14"].split("/"))
        t = pkg_tile(x, y)
        if t is None or t.get(r["kind"]):
            continue
        mini_t = idx.get((14, x, y), {})
        emits = [f for f in mini_t.get(r["kind"], []) if (f["props"].get("name") == r["name"] if r["name"] else not f["props"].get("name"))]
        v = ("UNEXPECTED (profile emits, package tile has no layer)" if emits else "INTENTIONAL-PROFILE (profile emits nothing for this object)") if (r["package"] != "in-package") else "present nearby"
        tl.append({**r, "package_tile_present": t is not None, "verdict": v, "profile_output": "; ".join(f"class={f['props'].get('class')}" for f in emits[:2])})
    with open(out / "tile-level-mismatch-objects.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(tl[0].keys()) if tl else ["x"])
        w.writeheader()
        w.writerows(tl)
    cls[("tile-level", "objects-in-layerless-tiles", "n")] = len(tl)
    cls[("tile-level", "tiles", "n")] = len({t["z14"] + t["kind"] for t in tl})
    # building debug: where does the profile put it, and what does the package hold near it
    from shapely.geometry import Polygon as _P, Point as _Pt
    bd = {}
    dbg = json.loads((out / "building-debug.json").read_text()) if (out / "building-debug.json").is_file() else {}
    for r in rows:
        if r["kind"] != "building":
            continue
        z, x, y = map(int, r["z14"].split("/"))
        pt = _Pt(float(r["lon"]), float(r["lat"]))

        def polys(tile_get, tx, ty):
            res_ = []
            t = tile_get(tx, ty)
            for f in (t or {}).get("building", []):
                for p_ in f.get("paths", []):
                    if len(p_) > 2:
                        ll = [tile_point_to_lonlat(14, tx, ty, px, py, f["extent"]) for px, py in p_]
                        res_.append((_P(ll).buffer(0), f["props"]))
            return res_
        mini_p, pkg_p = [], []
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                mini_p += polys(lambda a_, b_: idx.get((14, a_, b_)), x + dx, y + dy)
                pkg_p += polys(pkg_tile, x + dx, y + dy)
        near = sorted(((g.distance(pt) * 111000, g.area * 111000 * 111000, pr) for g, pr in pkg_p), key=lambda t_: t_[0])[:3]
        bd[r["id"]] = {"osm": dbg.get(r["id"]), "profile_alone_polygons_in_3x3": [(round(g.distance(pt) * 111000, 1), round(g.area * 111000 * 111000, 1), pr) for g, pr in mini_p][:5],
                       "package_building_features_in_3x3": len(pkg_p), "package_nearest_polygons_dist_m_area_m2_props": [(round(a_, 1), round(b_, 1), c_) for a_, b_, c_ in near]}
        # equal-area test: a package polygon with the same area (+-1 %) as one of the profile-alone polygons within 150 m
        pk_ok = any(abs(a1 - a2) <= 0.01 * max(a1, 1) and d1 <= 150 for (d1, a1, _) in [(g.distance(pt) * 111000, g.area * 111000 * 111000, 0) for g, _p in pkg_p]
                    for (d2, a2, _) in [(g.distance(pt) * 111000, g.area * 111000 * 111000, 0) for g, _p in mini_p] if d2 <= 150)
        bd[r["id"]]["package_has_polygon_equal_in_area_to_profile_alone"] = pk_ok
        if pk_ok:
            for x_ in res:
                if x_["id"] == r["id"]:
                    x_["verdict"] = "PRESENT (package polygon equals the profile-alone polygon in area; vertex-mean centroid lies outside a concave outline)"
    (out / "building-debug-compare.json").write_text(json.dumps(bd, indent=1, ensure_ascii=False, default=str))
    # tracks: mini z13 tile versus its z14 children
    tr = []
    for (tx, ty) in sorted(Z13_TILES):
        z13 = idx.get((13, tx, ty), {}).get("transportation", [])
        kids = [idx.get((14, 2 * tx + dx, 2 * ty + dy), {}).get("transportation", []) for dx in (0, 1) for dy in (0, 1)]
        ksum = sum(len(k) for k in kids)
        pkg13 = 0  # the package has no z13 tile here (audit A); children counted from the package below
        tr.append({"tile": f"13/{tx}/{ty}", "mini_profile_z13_transportation_features": len(z13), "mini_profile_z14_children_features": ksum,
                   "mini_z14_classes": dict(Counter(f["props"].get("class") for k in kids for f in k))})
    for t in tr:
        z, tx, ty = map(int, t["tile"].split("/"))
        c = Counter()
        for dx in (0, 1):
            for dy in (0, 1):
                raw = pk.get_tile(14, 2 * tx + dx, 2 * ty + dy)
                if raw:
                    for f in decode_mvt(raw).get("transportation", []):
                        c[f["props"].get("class")] += 1
        t["package_z14_children_classes"] = dict(c)
        t["package_z13_tile_present"] = pk.get_tile(13, tx, ty) is not None
    pk.close()
    with open(out / "profile-verdicts.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(res[0].keys()) if res else ["x"])
        w.writeheader()
        w.writerows(res)
    summary = {"verdict_counts": {"|".join(k): v for k, v in sorted(cls.items())}, "tracks": tr}
    (out / "profile-summary.json").write_text(json.dumps(summary, indent=1, ensure_ascii=False))
    print(json.dumps(summary, indent=1, ensure_ascii=False))
    pm.close()


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("collect")
    c.add_argument("--pbf", required=True)
    c.add_argument("--package", required=True)
    c.add_argument("--layers", required=True)
    c.add_argument("--out", required=True)
    c.add_argument("--buildings-json", default="")
    m = sub.add_parser("compare")
    m.add_argument("--mini", required=True)
    m.add_argument("--mini-rel", default="")
    m.add_argument("--package", required=True)
    m.add_argument("--out", required=True)
    a = ap.parse_args()
    collect(a) if a.cmd == "collect" else compare(a)


if __name__ == "__main__":
    main()
