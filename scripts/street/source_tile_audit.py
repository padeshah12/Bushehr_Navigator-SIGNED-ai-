#!/usr/bin/env python3
"""Reproducible audit of the built package against the OSM source it was built from.

Answers, with data and not by assumption:
  A. every z13/z14 tile that lies over the packaged core but is ABSENT from the archive: is it land, sea or coast,
     and does the OSM source hold anything inside it? (a missing tile is neither success nor error by itself)
  B. every z14 tile: does the source hold roads / buildings / POI-class objects / places that the tile does not carry?
  C. places: every OSM place node inside the land part vs the package; which old-rectangle places were removed and why
  D. rendering consequence: a missing tile renders as plain background (land colour) - harmless on land, wrong on sea.

Inputs: Geofabrik PBF (same snapshot as the package), boundary layers from osm_boundary.py, the package dir.
Needs: osmium CLI, pyosmium (pip install osmium), shapely>=2.
"""
import argparse
import csv
import json
import math
import random
import subprocess
import sys
from collections import Counter, defaultdict
from pathlib import Path

import osmium
from shapely import STRtree
from shapely.geometry import Point, box, shape
from shapely.ops import unary_union
from shapely.prepared import prep

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, tile_point_to_lonlat, tileid_to_zxy  # noqa: E402

Z = 14
N = 2 ** Z
POI_KEYS = ("amenity", "shop", "tourism", "office", "leisure", "historic", "craft", "healthcare", "emergency")
ROAD_VALUES = {"motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link", "secondary", "secondary_link",
               "tertiary", "tertiary_link", "unclassified", "residential", "living_street", "service", "track", "path",
               "footway", "cycleway", "pedestrian", "steps", "bridleway", "construction", "road"}


def tile_of(lon, lat, z=Z):
    n = 2 ** z
    x = int((lon + 180.0) / 360.0 * n)
    y = int((1.0 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2.0 * n)
    return min(max(x, 0), n - 1), min(max(y, 0), n - 1)


def tile_box(z, x, y):
    n = 2 ** z
    f = lambda yy: math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * yy / n))))
    return box(x / n * 360 - 180, f(y + 1), (x + 1) / n * 360 - 180, f(y))


def poi_desc(tags):
    k = next(k for k in POI_KEYS if k in tags)
    return f"{k}={tags.get(k)}|{'named' if tags.get('name') else 'unnamed'}"


class Source(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.flags = defaultdict(set)      # (x, y) -> {"road", "building", "poi", "place", "any"}
        self.places = []                    # (osm id, class, name, name:en, lon, lat)
        self.detail = defaultdict(Counter)  # (x, y, flag) -> {"highway=track": n, ...}  explains every mismatch
        self.ids = defaultdict(set)         # (x, y, flag) -> {"n123", "w456"}  which objects mark the tile

    def _mark(self, tiles, flag, desc="", oid=""):
        for t in tiles:
            if oid:
                self.ids[(t[0], t[1], flag)].add(oid)
            self.flags[t].add(flag)
            self.flags[t].add("any")
            if desc:
                self.detail[(t[0], t[1], flag)][desc] += 1

    def node(self, n):
        if not n.location.valid():
            return
        t = tile_of(n.location.lon, n.location.lat)
        tags = n.tags
        place = tags.get("place")
        if place:
            self._mark([t], "place", f"place={place}|{'named' if tags.get('name') else 'unnamed'}", f"n{n.id}")
            self.places.append((n.id, place, tags.get("name", ""), tags.get("name:en", ""), n.location.lon, n.location.lat))
        if any(k in tags for k in POI_KEYS):
            self._mark([t], "poi", poi_desc(tags), f"n{n.id}")

    def way(self, w):
        tags = w.tags
        road = tags.get("highway") in ROAD_VALUES
        building = "building" in tags
        poi = any(k in tags for k in POI_KEYS)
        if not (road or building or poi):
            return
        pts = []
        for nd in w.nodes:
            if nd.location.valid():
                pts.append((nd.location.lon, nd.location.lat))
        tiles = set()
        for i, (x0, y0) in enumerate(pts):
            tiles.add(tile_of(x0, y0))
            if i + 1 < len(pts):
                x1, y1 = pts[i + 1]
                steps = int(max(abs(x1 - x0), abs(y1 - y0)) / 0.002)
                for k in range(1, steps):
                    tiles.add(tile_of(x0 + (x1 - x0) * k / steps, y0 + (y1 - y0) * k / steps))
        if road:
            self._mark(tiles, "road", f"highway={tags.get('highway')}", f"w{w.id}")
        if building:
            self._mark(tiles, "building", "building", f"w{w.id}")
        if poi:
            self._mark(tiles, "poi", poi_desc(tags), f"w{w.id}")


def prov_name(props):
    norm = {"".join(c for c in k.lower() if c.isalnum()): v for k, v in props.items() if isinstance(v, str) and v}
    for k in ("admin1name", "adm1name", "adm1en", "admin1nameen", "name", "nameen"):
        if k in norm:
            return norm[k]
    for k, v in norm.items():
        if "name" in k and not any(b in k for b in ("alt", "ref", "pcode", "date")):
            return v
    return "?(" + ",".join(sorted(norm))[:80] + ")"


def load_geom(path):
    return unary_union([shape(f["geometry"]) for f in json.loads(Path(path).read_text())["features"]])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--package", required=True)
    ap.add_argument("--layers", required=True, help="directory with osm_boundary.py output")
    ap.add_argument("--out", required=True, help="output prefix")
    ap.add_argument("--old-rect", default="49.8428,27.1129,53.1709,30.4793", help="W,S,E,N of the previous rectangle package")
    ap.add_argument("--ocha-all", default="data/boundaries/ocha-iran-admin1-all.geojson")
    a = ap.parse_args()
    L = Path(a.layers)
    land = load_geom(L / "osm-land-part.geojson")
    core = load_geom(L / "boundary-core.geojson")
    clip = load_geom(L / "boundary-clip.geojson")
    pland, pcore = prep(land), prep(core)
    out = Path(a.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    work = out.parent / "audit-clip.osm.pbf"
    subprocess.run(["osmium", "extract", "--overwrite", "--strategy=smart", "-p", str(L / "boundary-clip.poly"), a.pbf, "-o", str(work)], check=True)
    src = Source()
    src.apply_file(str(work), locations=True)
    work.unlink()

    pm = PMTiles(Path(a.package) / "tiles.pmtiles")
    have = {}
    for tid, off, ln in pm.walk():
        z, x, y = tileid_to_zxy(tid)
        have.setdefault(z, set()).add((x, y))

    # tiles over the core at z13 and z14
    minx, miny, maxx, maxy = core.bounds
    expected = {}
    for z in (13, 14):
        x0, y1 = tile_of(minx, miny, z)
        x1, y0 = tile_of(maxx, maxy, z)
        expected[z] = {(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1) if pcore.intersects(tile_box(z, x, y))}
    report = {"A_missing_core_tiles": {}, "rendering_note": "A tile absent from the archive draws as the style background (land colour)."}
    rows = []
    has_objects = []
    for z in (13, 14):
        missing = sorted(expected[z] - have.get(z, set()))
        cats = Counter()
        for (x, y) in missing:
            tb = tile_box(z, x, y)
            lf = tb.intersection(land).area / tb.area
            if z == 14:
                flags = sorted(src.flags.get((x, y), set()) - {"any"})
            else:  # z13 tile = four z14 tiles
                flags = sorted(set().union(*(src.flags.get((2 * x + dx, 2 * y + dy), set()) for dx in (0, 1) for dy in (0, 1))) - {"any"})
            if lf >= 0.999:
                cat = "land, nothing in OSM source (legitimately empty)" if not flags else "land, OSM source HAS objects (check)"
            elif lf <= 0.001:
                cat = "sea only" + (" with OSM objects (check)" if flags else "")
            else:
                cat = "coast (part land)" + (" with OSM objects (check)" if flags else ", nothing in OSM source")
            cats[cat] += 1
            c = tb.centroid
            kids = [(2 * x + dx, 2 * y + dy) for dx in (0, 1) for dy in (0, 1)]
            det = ""
            if flags:
                dc = Counter()
                for (kx, ky) in ([(x, y)] if z == 14 else kids):
                    for fl in flags:
                        dc.update(src.detail.get((kx, ky, fl), {}))
                det = "; ".join(f"{k} x{v}" for k, v in dc.most_common(8))
            rows.append({"z": z, "x": x, "y": y, "lon": round(c.x, 5), "lat": round(c.y, 5), "land_fraction": round(lf, 4),
                         "osm_objects": "+".join(flags), "source_detail": det,
                         "z14_children_present": ("%d/4" % sum(k in have.get(14, set()) for k in kids)) if z == 13 else "",
                         "category": cat})
            if flags:
                has_objects.append(rows[-1])
        report["A_missing_core_tiles"][f"z{z}"] = {"expected_over_core": len(expected[z]), "present": len(expected[z] & have.get(z, set())),
                                                   "missing": len(missing), "by_category": dict(cats)}
    with open(str(out) + "-missing-tiles.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()) if rows else ["z"])
        w.writeheader()
        w.writerows(rows)

    # B. every z14 tile present: does the tile carry what the source holds?
    contra = Counter()
    contra_examples = defaultdict(list)
    contra_detail = defaultdict(Counter)
    tile_map = defaultdict(list)
    layer_map = {"road": "transportation", "building": "building", "poi": "poi", "place": "place"}
    checked = 0
    src_cnt, pkg_cnt = Counter(), Counter()
    for (x, y) in sorted(have.get(14, set())):
        if (x, y) not in src.flags:
            continue
        tile = decode_mvt(pm.get_tile(14, x, y))
        checked += 1
        for flag, layer in layer_map.items():
            if flag in src.flags[(x, y)]:
                src_cnt[flag] += 1
                if tile.get(layer):
                    pkg_cnt[flag] += 1
            if flag in src.flags[(x, y)] and not tile.get(layer):
                contra[flag] += 1
                contra_detail[flag].update(src.detail.get((x, y, flag), {}))
                tile_map[flag].append({"tile": f"14/{x}/{y}", "objects": sorted(src.ids.get((x, y, flag), [])), "detail": dict(src.detail.get((x, y, flag), {}))})
                if len(contra_examples[flag]) < 5:
                    contra_examples[flag].append([14, x, y])
    report["A_missing_core_tiles"]["tiles_with_source_objects"] = has_objects
    report["B_source_has_but_tile_lacks"] = {"z14_tiles_present": len(have.get(14, set())), "tiles_with_source_objects_checked": checked,
                                             "tiles_where_source_has": dict(src_cnt), "of_those_tile_carries_layer": dict(pkg_cnt), "mismatches": dict(contra), "examples": dict(contra_examples),
                                             "mismatch_tile_to_objects": dict(tile_map),
                                             "mismatch_source_objects": {k: dict(v.most_common(25)) for k, v in contra_detail.items()},
                                             "note": "POI/building tags in OSM may legitimately be dropped by the OpenMapTiles profile (e.g. unnamed or unmapped classes); roads and places must match."}

    # C. places: source nodes inside the land part vs the package
    pkg_places = {}
    for (x, y) in have.get(14, set()):
        tile = decode_mvt(pm.get_tile(14, x, y))
        for f in tile.get("place", []):
            if f["type"] == 1 and f.get("points"):
                px, py = f["points"][0]
                lon, lat = tile_point_to_lonlat(14, x, y, px, py, f["extent"])
                nm = f["props"].get("name", "")
                pkg_places[(nm, round(lon, 3), round(lat, 3))] = f["props"].get("class", "")
    pkg_names = {(k[0], v) for k, v in pkg_places.items()}
    in_land, outside, absent = Counter(), Counter(), []
    prov = None
    if Path(a.ocha_all).is_file():
        prov = [(shape(f["geometry"]), prov_name(f.get("properties") or {}))
                for f in json.loads(Path(a.ocha_all).read_text())["features"]]
    removed_by = defaultdict(Counter)
    W, S, E, Nn = map(float, a.old_rect.split(","))
    for pid, cls, nm, nme, lon, lat in src.places:
        pt = Point(lon, lat)
        if pland.contains(pt) or pcore.contains(pt):
            in_land[cls] += 1
            if cls in ("city", "town", "village") and nm and (nm, cls) not in pkg_names:
                absent.append((pid, cls, nm, round(lon, 4), round(lat, 4)))
    # places that the OLD rectangle contained but the polygon package does not (explained by province/sea)
    class RectPlaces(osmium.SimpleHandler):
        def __init__(self):
            super().__init__()
            self.rows = []

        def node(self, n):
            pl = n.tags.get("place")
            if pl in ("city", "town", "village") and n.location.valid() and W <= n.location.lon <= E and S <= n.location.lat <= Nn:
                self.rows.append((n.id, pl, n.tags.get("name", ""), n.location.lon, n.location.lat))

    rp = RectPlaces()
    rp.apply_file(a.pbf)
    rect_places = rp.rows
    for pid, cls, nm, lon, lat in rect_places:
        pt = Point(lon, lat)
        if pcore.contains(pt) or pland.contains(pt):
            continue
        where = "outside Bushehr land+5 km sea"
        if prov:
            hit = next((n for g, n in prov if g.contains(pt)), None)
            where = f"in {hit}" if hit and "ushehr" not in hit else (where if hit is None else "Bushehr, sea beyond 5 km")
        removed_by[cls][where] += 1
    report["C_places"] = {
        "osm_places_inside_core_by_class": dict(in_land),
        "package_place_features_distinct_name_class": len(pkg_names),
        "city_town_village_in_core_not_in_package": len(absent), "absent_examples": absent[:40],
        "old_rectangle_places_removed_by_class_and_reason": {k: dict(v) for k, v in removed_by.items()},
        "old_rectangle_city_town_village_total": Counter(c for _, c, *_ in rect_places),
    }
    pm.close()
    Path(str(out) + ".json").write_text(json.dumps(report, indent=2, ensure_ascii=False, default=dict), encoding="utf-8")
    md = ["## Source vs package audit", ""]
    for z, r in report["A_missing_core_tiles"].items():
        if z == "tiles_with_source_objects":
            continue
        md.append(f"- {z}: {r['missing']} of {r['expected_over_core']} core tiles absent; {r['by_category']}")
    b = report["B_source_has_but_tile_lacks"]
    for t in has_objects:
        md.append(f"- ABSENT tile with source objects: z{t['z']}/{t['x']}/{t['y']} ({t['lon']},{t['lat']}) {t['osm_objects']}: {t['source_detail']}; z14 children present {t['z14_children_present']}")
    md.append(f"- mismatch source objects: {b['mismatch_source_objects']}")
    md += [f"- z14 tiles checked against the source: {b['tiles_with_source_objects_checked']}; source has but tile lacks: {b['mismatches']}",
           f"- places in core by class: {report['C_places']['osm_places_inside_core_by_class']}",
           f"- city/town/village in core but not in package: {report['C_places']['city_town_village_in_core_not_in_package']}",
           f"- old rectangle places removed (class: reason: count): {report['C_places']['old_rectangle_places_removed_by_class_and_reason']}"]
    Path(str(out) + ".md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n".join(md))


if __name__ == "__main__":
    main()
