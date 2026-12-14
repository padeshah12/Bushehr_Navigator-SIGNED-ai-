#!/usr/bin/env python3
"""Per-area coverage report for the street package, computed from the tiles themselves.

For each reference place (scripts/street/reference_places.py) it reports what is really in the
archive at several zooms, finds the nearest OSM place with the Persian name and its distance from
the cited coordinate, samples inter-city corridors and a random set of villages. Gaps are printed,
not hidden. Hard failures exit non-zero.
"""
import argparse
import json
import math
import random
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, lonlat_to_tile, tile_point_to_lonlat  # noqa: E402
from reference_places import CORRIDORS, EXTRA_VIEWS, PLACES  # noqa: E402

LAYERS = ("transportation", "building", "place", "poi", "water", "landcover", "landuse", "aeroway")
MAJOR = ("motorway", "trunk", "primary", "secondary", "tertiary")


def km(lat1, lon1, lat2, lon2):
    p = math.pi / 180
    a = math.sin((lat2 - lat1) * p / 2) ** 2 + math.cos(lat1 * p) * math.cos(lat2 * p) * math.sin((lon2 - lon1) * p / 2) ** 2
    return 12742 * math.asin(math.sqrt(a))


class Cache:
    def __init__(self, pm):
        self.pm, self.store = pm, {}

    def tile(self, z, x, y):
        key = (z, x, y)
        if key not in self.store:
            raw = self.pm.get_tile(z, x, y)
            self.store[key] = None if raw is None else decode_mvt(raw)
        return self.store[key]

    def around(self, lon, lat, z, radius=1):
        cx, cy = lonlat_to_tile(lon, lat, z)
        out = []
        for dx in range(-radius, radius + 1):
            for dy in range(-radius, radius + 1):
                t = self.tile(z, cx + dx, cy + dy)
                if t is not None:
                    out.append((cx + dx, cy + dy, t))
        return cx, cy, out


def summarize(tiles):
    counts, roads = Counter(), Counter()
    for _, _, t in tiles:
        for layer, feats in t.items():
            counts[layer] += len(feats)
            if layer == "transportation":
                for f in feats:
                    roads[f["props"].get("class")] += 1
    return {k: counts[k] for k in LAYERS if counts[k]}, dict(roads)


def places_in(cache, lon, lat, z=10, radius=1):
    cx, cy, tiles = cache.around(lon, lat, z, radius)
    found = []
    for tx, ty, t in tiles:
        for f in t.get("place", []):
            for (x, y) in f.get("points", []):
                plon, plat = tile_point_to_lonlat(z, tx, ty, x, y, f["extent"])
                found.append((plon, plat, f["props"]))
    return found


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("package")
    ap.add_argument("--report", required=True)
    a = ap.parse_args()
    pm = PMTiles(Path(a.package) / "tiles.pmtiles")
    cache = Cache(pm)
    fails, warns = [], []
    zooms = [z for z in (8, 10, 12, 13, 14) if pm.min_zoom <= z <= pm.max_zoom]
    areas = {}

    for name, (lat, lon, fa, source, conf) in PLACES.items():
        row = {"reference": {"lat": lat, "lon": lon, "source": source, "confidence": conf}, "zoom": {}}
        for z in zooms:
            cx, cy, tiles = cache.around(lon, lat, z)
            counts, roads = summarize(tiles)
            row["zoom"][f"z{z}"] = {"tiles_of_9": len(tiles), "features": counts, "road_classes": roads}
            if not any(t for t in tiles):
                (fails if conf == "page" else warns).append(f"{name}: no tile at z{z}")
        z12 = row["zoom"].get("z12", {})
        if not z12.get("features", {}).get("transportation"):
            (fails if conf == "page" else warns).append(f"{name}: no road data at z12")
        # nearest OSM place carrying the Persian name
        best = None
        for plon, plat, props in places_in(cache, lon, lat, 10, 2):
            nm = props.get("name") or ""
            if fa in nm:
                d = km(lat, lon, plat, plon)
                if best is None or d < best["km"]:
                    best = {"km": round(d, 2), "name": nm, "name_en": props.get("name_en"), "class": props.get("class"),
                            "lat": round(plat, 5), "lon": round(plon, 5)}
        row["osm_place"] = best
        if best is None:
            (fails if conf == "page" else warns).append(f"{name}: no OSM place named like '{fa}' near the reference")
        elif best["km"] > 8:
            (fails if conf == "page" else warns).append(f"{name}: nearest OSM place is {best['km']} km from the cited coordinate")
        areas[name] = row

    views = {}
    for name, (lat, lon) in EXTRA_VIEWS.items():
        z = min(12, pm.max_zoom)
        _, _, tiles = cache.around(lon, lat, z)
        views[name] = summarize(tiles)[0]

    # corridors: is a major road within ~7 km of points along the straight line between two towns
    corridors = {}
    z = min(13, pm.max_zoom)
    for p, q in CORRIDORS:
        (la1, lo1, *_), (la2, lo2, *_) = PLACES[p], PLACES[q]
        length = km(la1, lo1, la2, lo2)
        n = max(2, int(length // 8))
        hit = 0
        for i in range(n + 1):
            t = i / n
            _, _, tiles = cache.around(lo1 + (lo2 - lo1) * t, la1 + (la2 - la1) * t, z)
            if any(f["props"].get("class") in MAJOR for _, _, tt in tiles for f in tt.get("transportation", [])):
                hit += 1
        corridors[f"{p} - {q}"] = {"straight_km": round(length, 1), "samples": n + 1, "with_major_road_nearby": hit}
        if hit / (n + 1) < 0.8:
            warns.append(f"corridor {p}-{q}: only {hit}/{n + 1} samples have a major road within ~7 km")

    # random villages across the archive
    w, s, e, nn = pm.bounds
    x0, y1 = lonlat_to_tile(w, s, 10)
    x1, y0 = lonlat_to_tile(e, nn, 10)
    villages = []
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            t = cache.tile(10, x, y)
            if not t:
                continue
            for f in t.get("place", []):
                if f["props"].get("class") == "village":
                    for (px, py) in f.get("points", []):
                        plon, plat = tile_point_to_lonlat(10, x, y, px, py, f["extent"])
                        villages.append((round(plon, 4), round(plat, 4), f["props"].get("name")))
    villages = sorted(set(villages))  # tile buffers repeat features across neighbouring tiles
    random.Random(2026).shuffle(villages)
    sample = villages[:60]
    v_roads = v_build = v_none = 0
    for plon, plat, _ in sample:
        _, _, tiles = cache.around(plon, plat, pm.max_zoom)
        counts, _ = summarize(tiles)
        v_roads += bool(counts.get("transportation"))
        v_build += bool(counts.get("building"))
        v_none += not (counts.get("transportation") or counts.get("building"))
    village_report = {"distinct_villages_z10": len(villages), "sampled": len(sample),
                      f"with_roads_z{pm.max_zoom}": v_roads, f"with_buildings_z{pm.max_zoom}": v_build,
                      "with_neither": v_none}
    if sample and v_none / len(sample) > 0.5:
        warns.append(f"{v_none}/{len(sample)} sampled villages have no road or building in the 3x3 z{pm.max_zoom} tiles")

    report = {"ok": not fails, "failures": fails, "warnings": warns, "areas": areas, "views": views,
              "corridors": corridors, "villages": village_report, "max_native_zoom": pm.max_zoom,
              "note": f"Zoom above {pm.max_zoom} is overzoom of z{pm.max_zoom} data; it adds no detail."}
    base = Path(a.report)
    base.parent.mkdir(parents=True, exist_ok=True)
    base.with_suffix(".json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    md = ["# Coverage report", "", f"Result: **{'PASS' if report['ok'] else 'FAIL'}**  (native max zoom z{pm.max_zoom}; higher zoom is overzoom)", "",
          "| Area | OSM place (distance from cited coord) | z12 roads | z14 roads | z14 buildings | z14 POI | confidence |",
          "|---|---|---|---|---|---|---|"]
    for name, row in areas.items():
        o = row["osm_place"]
        z12 = row["zoom"].get("z12", {}).get("features", {})
        z14 = row["zoom"].get(f"z{pm.max_zoom}", {}).get("features", {})
        md.append(f"| {name} | {(o['name'] + ' / ' + str(o['name_en']) + f' ({o['class']}, {o['km']} km)') if o else 'NOT FOUND'} | "
                  f"{z12.get('transportation', 0)} | {z14.get('transportation', 0)} | {z14.get('building', 0)} | {z14.get('poi', 0)} | {row['reference']['confidence']} |")
    md += ["", "## Corridors (straight line between towns, major road within ~7 km of each sample)"]
    md += [f"- {k}: {v['with_major_road_nearby']}/{v['samples']} samples ({v['straight_km']} km)" for k, v in corridors.items()]
    md += ["", "## Villages", f"- {village_report}", "", "## Views", f"- {views}", ""]
    if warns:
        md += ["## Warnings (gaps, not hidden)"] + [f"- {w_}" for w_ in warns]
    if fails:
        md += ["## Failures"] + [f"- {f_}" for f_ in fails]
    base.with_suffix(".md").write_text("\n".join(md), encoding="utf-8")
    print("\n".join(md))
    sys.exit(1 if fails else 0)


if __name__ == "__main__":
    main()
