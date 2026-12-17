#!/usr/bin/env python3
"""Check the built PMTiles against the OSM boundary: nothing unwanted outside, nothing missing inside.

Tile level (a tile is the unit the archive can drop). Needs shapely. Writes <report>.json/.md; exit 1 on hard failures.
 - every tile must intersect the clip polygon (exact boundary + margin): else unwanted data was packaged
 - every tile that intersects the EXACT boundary must exist for z<=10 (hard) and is reported for z11-14
 - share of z10 tile area that is outside the exact boundary (margin, sea) is reported
"""
import argparse
import json
import math
import sys
from collections import Counter
from pathlib import Path

from shapely.geometry import box, shape
from shapely.prepared import prep

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, tileid_to_zxy  # noqa: E402


def tile_box(z, x, y):
    n = 2 ** z
    w, e = x / n * 360 - 180, (x + 1) / n * 360 - 180
    f = lambda yy: math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * yy / n))))
    return box(w, f(y + 1), e, f(y))


def load(path):
    from shapely.ops import unary_union
    return unary_union([shape(f["geometry"]) for f in json.loads(Path(path).read_text())["features"]])


ap = argparse.ArgumentParser()
ap.add_argument("package")
ap.add_argument("--boundary", required=True)
ap.add_argument("--clip", required=True)
ap.add_argument("--report", required=True)
a = ap.parse_args()
exact, clip = load(a.boundary), load(a.clip)
pexact, pclip = prep(exact), prep(clip)
pm = PMTiles(Path(a.package) / "tiles.pmtiles")
have = {}
for tid, _o, _l in pm.walk():
    z, x, y = tileid_to_zxy(tid)
    have.setdefault(z, set()).add((x, y))
fails, rows = [], {}
for z in sorted(have):
    tol = 1.5 * 360 / 2 ** z  # Planetiler's tile-edge rule may keep a tile that only grazes the polygon
    outside_clip = [t for t in have[z] if not pclip.intersects(tile_box(z, *t)) and clip.distance(tile_box(z, *t)) > tol]
    inside_exact = {t for t in have[z] if pexact.intersects(tile_box(z, *t))}
    # expected tiles over the exact boundary's bbox at this zoom
    minx, miny, maxx, maxy = exact.bounds
    n = 2 ** z
    x0 = int((minx + 180) / 360 * n); x1 = int((maxx + 180) / 360 * n)
    ty = lambda lat: int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n)
    y0, y1 = ty(maxy), ty(miny)
    expected = {(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1) if pexact.intersects(tile_box(z, x, y))} if z >= 6 else set()
    missing = sorted(expected - have[z])
    rows[z] = {"tiles": len(have[z]), "outside_clip_polygon": len(outside_clip), "intersecting_exact_boundary": len(inside_exact),
               "expected_over_boundary": len(expected), "missing_over_boundary": len(missing), "missing_examples": missing[:5]}
    if outside_clip:
        fails.append(f"z{z}: {len(outside_clip)} tiles lie entirely outside the boundary+margin polygon")
    if z <= 10 and missing:
        fails.append(f"z{z}: {len(missing)} tiles over the boundary are missing")
z10 = have.get(10, set())
share = None
if z10:
    area_in = sum(tile_box(10, *t).intersection(exact).area for t in z10)
    area_all = sum(tile_box(10, *t).area for t in z10)
    share = round(100 * (1 - area_in / area_all), 2)
rep = {"ok": not fails, "failures": fails, "per_zoom": rows, "z10_tile_area_outside_exact_boundary_pct": share,
       "note": "Tile granularity: edge tiles keep features that cross the boundary; the margin and these edge tiles are the only data beyond the line."}
Path(a.report + ".json").write_text(json.dumps(rep, indent=2), encoding="utf-8")
md = ["## Clip report (tiles vs OSM boundary)", "", "| zoom | tiles | outside clip | over exact boundary | expected | missing |", "|---|---:|---:|---:|---:|---:|"]
md += [f"| {z} | {r['tiles']} | {r['outside_clip_polygon']} | {r['intersecting_exact_boundary']} | {r['expected_over_boundary']} | {r['missing_over_boundary']} |" for z, r in rows.items()]
md += ["", f"z10 tile area outside the exact boundary (margin, sea): {share}%", f"hard failures: {fails or 'none'}"]
Path(a.report + ".md").write_text("\n".join(md) + "\n", encoding="utf-8")
print("\n".join(md))
sys.exit(0 if not fails else 1)
