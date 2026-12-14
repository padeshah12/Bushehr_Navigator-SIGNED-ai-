#!/usr/bin/env python3
"""Quantify what the street package's rectangular cut contains relative to the two Bushehr boundary candidates.

Documentation only. It approves nothing, moves no coordinate and writes no approval flag.
Needs shapely>=2 and pyproj. Inputs are the GeoJSON files produced by scripts/fetch-boundary-sources.py.
"""
import argparse
import json
from pathlib import Path

from pyproj import Transformer
from shapely.geometry import box, shape
from shapely.ops import transform, unary_union

# Same rectangle the tile build uses (scripts/street/province_bbox.py output, W,S,E,N).
RECT = (49.8428, 27.1129, 53.1709, 30.4793)
UTM39N = Transformer.from_crs(4326, 32639, always_xy=True).transform


def load(path):
    geoms = [shape(f["geometry"]) for f in json.load(open(path))["features"]]
    return unary_union(geoms)


def km2(g):
    return transform(UTM39N, g).area / 1e6


def where(g):
    c = g.representative_point()
    minx, miny, maxx, maxy = g.bounds
    return {"area_km2": round(km2(g), 2), "point_lonlat": [round(c.x, 4), round(c.y, 4)],
            "bounds_lonlat": [round(minx, 4), round(miny, 4), round(maxx, 4), round(maxy, 4)]}


def parts(g, n=8):
    gs = list(g.geoms) if hasattr(g, "geoms") else [g]
    gs = sorted(gs, key=km2, reverse=True)
    return [where(p) for p in gs[:n] if km2(p) > 0.5]


ap = argparse.ArgumentParser()
ap.add_argument("--osm", default="data/boundaries/bushehr-osm-admin4.geojson")
ap.add_argument("--ocha", default="data/boundaries/ocha-bushehr-admin1.geojson")
ap.add_argument("--ocha-all", default="data/boundaries/ocha-iran-admin1-all.geojson")
ap.add_argument("--out", default="boundary-extent-report.json")
a = ap.parse_args()

rect = box(*RECT)
osm, ocha = load(a.osm), load(a.ocha)
union, inter = osm.union(ocha), osm.intersection(ocha)
rect_km2 = km2(rect)
rep = {
    "rectangle_lonlat_WSEN": RECT,
    "rectangle_area_km2": round(rect_km2, 1),
    "osm": {"area_km2": round(km2(osm), 1), "inside_rectangle_km2": round(km2(osm.intersection(rect)), 1),
            "outside_rectangle_km2": round(km2(osm.difference(rect)), 3)},
    "ocha": {"area_km2": round(km2(ocha), 1), "inside_rectangle_km2": round(km2(ocha.intersection(rect)), 1),
             "outside_rectangle_km2": round(km2(ocha.difference(rect)), 3)},
    "rectangle_share_inside_osm_pct": round(100 * km2(rect.intersection(osm)) / rect_km2, 2),
    "rectangle_share_inside_ocha_pct": round(100 * km2(rect.intersection(ocha)) / rect_km2, 2),
    "rectangle_share_outside_both_pct": round(100 * km2(rect.difference(union)) / rect_km2, 2),
    "agreement_km2": round(km2(inter), 1),
    "osm_only_km2": round(km2(osm.difference(ocha)), 1),
    "ocha_only_km2": round(km2(ocha.difference(osm)), 1),
    "osm_only_largest_parts": parts(osm.difference(ocha)),
    "ocha_only_largest_parts": parts(ocha.difference(osm)),
    "note": ("'Outside both' includes sea (the Gulf) and neighbouring provinces; the rectangle was chosen so "
             "that neither candidate is clipped, so no boundary decision is baked into the tiles."),
}
if Path(a.ocha_all).is_file():
    neigh = []
    for f in json.load(open(a.ocha_all))["features"]:
        g = shape(f["geometry"])
        pr = f.get("properties") or {}
        name = next((pr[k] for k in pr if k.lower() in ("adm1_en", "admin1name_en", "admin1name", "adm1name") and pr[k]), "?")
        part = g.intersection(rect).difference(ocha)
        if km2(part) > 1:
            neigh.append({"province": name, "rectangle_area_outside_bushehr_km2": round(km2(part), 1)})
    rep["ocha_admin1_overlapping_rectangle_outside_bushehr"] = sorted(
        neigh, key=lambda x: -x["rectangle_area_outside_bushehr_km2"])
Path(a.out).write_text(json.dumps(rep, indent=2, ensure_ascii=False), encoding="utf-8")
print(json.dumps(rep, indent=2, ensure_ascii=False))
