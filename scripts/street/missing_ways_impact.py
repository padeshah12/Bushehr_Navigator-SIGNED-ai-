#!/usr/bin/env python3
"""The three member ways of relation 269575 that are not in the Geofabrik extract: what are they, and do they matter?

Fetches each from the OSM API (needs internet; CI only), rebuilds the relation geometry with and without them and
reports the difference against the land part and the core used for clipping. Informational; it changes nothing.
"""
import argparse
import json
import subprocess
import sys
import urllib.request
from pathlib import Path

from shapely.geometry import LineString, shape
from shapely.ops import polygonize_full, transform, unary_union

sys.path.insert(0, str(Path(__file__).parent))
import osm_boundary as ob  # noqa: E402
from pyproj import Transformer  # noqa: E402

TO_WGS = Transformer.from_crs(32639, 4326, always_xy=True).transform

ap = argparse.ArgumentParser()
ap.add_argument("--pbf", required=True)
ap.add_argument("--layers", required=True)
ap.add_argument("--out", required=True)
a = ap.parse_args()
tmp = Path(a.out).parent / "mw-admin4.osm.pbf"
subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", str(tmp), a.pbf, "r/admin_level=4"], check=True)
opl = subprocess.run(["osmium", "cat", str(tmp), "-f", "opl"], check=True, capture_output=True, text=True).stdout
tmp.unlink()
rel, ways, wtags, nodes = ob.parse_opl(opl)
outer = [int(m.split("@")[0][1:]) for m in rel["M"].split(",") if m.startswith("w") and not m.endswith("@inner")]
missing = [w for w in outer if w not in ways]


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "bushehr-navigator-audit/1.0 (github.com/padeshah12)"})
    return json.load(urllib.request.urlopen(req, timeout=60))


info, extra = [], []
for w in missing:
    d = get(f"https://api.openstreetmap.org/api/0.6/way/{w}/full.json")
    els = d["elements"]
    way = next(e for e in els if e["type"] == "way")
    pts = {e["id"]: (e["lon"], e["lat"]) for e in els if e["type"] == "node"}
    line = LineString([pts[n] for n in way["nodes"]])
    extra.append(line)
    in_snapshot = sum(1 for n in way["nodes"] if n in nodes)
    info.append({"way": w, "version": way.get("version"), "timestamp": way.get("timestamp"), "tags": way.get("tags", {}),
                 "nodes": len(way["nodes"]), "nodes_already_in_snapshot": in_snapshot,
                 "length_km": round(transform(ob.TO_UTM, line).length / 1000, 3),
                 "bounds_lonlat_WSEN": [round(v, 5) for v in line.bounds], "start": line.coords[0], "end": line.coords[-1]})


def build(extra_lines):
    lines = [LineString([nodes[n] for n in ways[w] if n in nodes]) for w in outer if w in ways and len([n for n in ways[w] if n in nodes]) > 1]
    faces, cuts, dangles, invalid = polygonize_full(unary_union(lines + extra_lines))
    gap = round(transform(ob.TO_UTM, unary_union([dangles, cuts])).length / 1000, 3) if (not dangles.is_empty or not cuts.is_empty) else 0.0
    return unary_union(list(faces.geoms)), gap


without, gap0 = build([])
withw, gap1 = build(extra)
L = Path(a.layers)
land = unary_union([shape(f["geometry"]) for f in json.loads((L / "osm-land-part.geojson").read_text())["features"]])
core = unary_union([shape(f["geometry"]) for f in json.loads((L / "boundary-core.geojson").read_text())["features"]])
clip = unary_union([shape(f["geometry"]) for f in json.loads((L / "boundary-clip.geojson").read_text())["features"]])
added, removed = withw.difference(without), without.difference(withw)
land_u = transform(ob.TO_UTM, land)
near_land = transform(TO_WGS, land_u.buffer(8000))  # core keeps 5 km of sea, clip adds 3 km margin
res = {
    "missing_ways": info,
    "without_them": {"area_km2": round(ob.km2(without), 3), "gap_km": gap0},
    "with_them": {"area_km2": round(ob.km2(withw), 3), "gap_km": gap1},
    "geometry_added_km2": round(ob.km2(added), 3), "geometry_removed_km2": round(ob.km2(removed), 3),
    "added_inside_land_part_km2": round(ob.km2(added.intersection(land)), 3),
    "added_inside_core_km2": round(ob.km2(added.intersection(core)), 3),
    "added_inside_clip_km2": round(ob.km2(added.intersection(clip)), 3),
    "removed_inside_clip_km2": round(ob.km2(removed.intersection(clip)), 3),
    "added_within_8km_of_land_km2": round(ob.km2(added.intersection(near_land)), 3),
    "removed_inside_land_part_km2": round(ob.km2(removed.intersection(land)), 3),
    "removed_inside_core_km2": round(ob.km2(removed.intersection(core)), 3),
}
res["test"] = {"name": "M1 the 3 missing ways change neither land part, core nor clip", "tolerance_km2": 0.001,
               "status": "PASS" if max(res["added_inside_land_part_km2"], res["added_inside_core_km2"], res["added_inside_clip_km2"], res["added_within_8km_of_land_km2"],
                                       res["removed_inside_land_part_km2"], res["removed_inside_core_km2"], res["removed_inside_clip_km2"]) <= 0.001 and gap0 == 0.0 else "FAIL"}
Path(a.out).write_text(json.dumps(res, indent=2, ensure_ascii=False), encoding="utf-8")
print(json.dumps(res, indent=2, ensure_ascii=False))
