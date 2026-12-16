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
from shapely.geometry import Point

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, tileid_to_zxy  # noqa: E402
from source_tile_audit import POI_KEYS, tile_of  # noqa: E402

Z13_TILES = {(5255, 3386), (5256, 3386), (5262, 3388)}


class Objs(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.rows = []   # dict(id, kind(poi|place|track), key, name, lon, lat, tags)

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
    h = Objs()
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
        layer = {"poi": "poi", "place": "place", "track": "transportation"}[r["kind"]]
        found = "no-name" if (not r["name"] and r["kind"] != "track") else None
        if r["kind"] == "track":
            found = "n/a"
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
    (out / "missing-ids.txt").write_text("\n".join(sorted({m["id"] for m in miss})) + "\n")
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
    rows = list(csv.DictReader(open(out / "missing-objects.csv", encoding="utf-8")))
    res, cls = [], Counter()
    for r in rows:
        z, x, y = map(int, r["z14"].split("/"))
        layer = {"poi": "poi", "place": "place", "track": "transportation"}[r["kind"]]
        if r["kind"] == "track":
            continue
        feats = []
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                feats += idx.get((14, x + dx, y + dy), {}).get(layer, [])
        if r["name"]:
            hit = [f for f in feats if f["props"].get("name") == r["name"]]
        else:
            hit = feats  # mini PBF holds only missing objects, so any feature near an unnamed object is a candidate
        verdict = "UNEXPECTED (profile emits it, package lacks it)" if hit else "INTENTIONAL-PROFILE (profile emits nothing for it)"
        detail = "; ".join(f"class={f['props'].get('class')} subclass={f['props'].get('subclass')}" for f in hit[:2])
        res.append({**r, "verdict": verdict, "profile_output": detail})
        cls[(r["kind"], r["key"], verdict.split(" ")[0])] += 1
    # tracks: mini z13 tile versus its z14 children
    tr = []
    for (tx, ty) in sorted(Z13_TILES):
        z13 = idx.get((13, tx, ty), {}).get("transportation", [])
        kids = [idx.get((14, 2 * tx + dx, 2 * ty + dy), {}).get("transportation", []) for dx in (0, 1) for dy in (0, 1)]
        ksum = sum(len(k) for k in kids)
        pkg13 = 0  # the package has no z13 tile here (audit A); children counted from the package below
        tr.append({"tile": f"13/{tx}/{ty}", "mini_profile_z13_transportation_features": len(z13), "mini_profile_z14_children_features": ksum,
                   "mini_z14_classes": dict(Counter(f["props"].get("class") for k in kids for f in k))})
    pk = PMTiles(Path(a.package) / "tiles.pmtiles")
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
    m = sub.add_parser("compare")
    m.add_argument("--mini", required=True)
    m.add_argument("--package", required=True)
    m.add_argument("--out", required=True)
    a = ap.parse_args()
    collect(a) if a.cmd == "collect" else compare(a)


if __name__ == "__main__":
    main()
