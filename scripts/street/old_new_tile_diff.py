#!/usr/bin/env python3
"""Feature-level diff of the z12 tiles around the 12 cited areas: old rectangle package vs new polygon package.

Explains (or fails to explain) the earlier report figures Deylam 233->231, Asaluyeh 708->670, Jam 931->926.
For each area, 3x3 z12 tiles. A feature is fingerprinted by (layer, geometry type, properties, coordinates).
  identical        same fingerprint in both
  changed-geometry same layer + properties exist on both sides but the geometry differs (clipped at the polygon edge, or merged differently)
  old-only (lost)  present only in the old package: centroid inside or outside the clip polygon?
  new-only         present only in the new package
Status per area: PASS if every lost/changed old feature is outside the clip or within 2 km of its edge; NEEDS REVIEW otherwise (listed).
Usage: old_new_tile_diff.py OLD_PKG_DIR NEW_PKG_DIR CLIP.geojson OUT_DIR
"""
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

from shapely.geometry import Point, shape
from shapely.ops import unary_union

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, tile_point_to_lonlat  # noqa: E402
from reference_places import PLACES  # noqa: E402
from source_tile_audit import tile_of  # noqa: E402

old_dir, new_dir, clip_path, out = map(Path, sys.argv[1:5])
out.mkdir(parents=True, exist_ok=True)
clip = unary_union([shape(f["geometry"]) for f in json.loads(clip_path.read_text())["features"]])
old, new = PMTiles(old_dir / "tiles.pmtiles"), PMTiles(new_dir / "tiles.pmtiles")
DEG_M = 111_000.0


def feats(pm, z, x, y):
    raw = pm.get_tile(z, x, y)
    res = []
    for layer, items in (decode_mvt(raw) if raw else {}).items():
        for f in items:
            geo = f.get("points") or f.get("paths") or []
            key = (layer, f["type"], json.dumps(f["props"], sort_keys=True, ensure_ascii=False), json.dumps(geo))
            verts = list(f["points"]) if f.get("points") else [v for p in f.get("paths", []) for v in p]
            res.append((key, layer, f["props"], verts[:400], f["extent"]))
    return res


report, tests = {}, []
for name, rec in PLACES.items():
    x0, y0 = tile_of(rec[1], rec[0], 12)
    lost, gained, changed, same, per_layer = [], [], [], 0, defaultdict(Counter)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            x, y = x0 + dx, y0 + dy
            o, n = feats(old, 12, x, y), feats(new, 12, x, y)
            oc, nc = Counter(k[0] for k in o), Counter(k[0] for k in n)
            same += sum((oc & nc).values())
            o_only = [f for f in o if (oc - nc).get(f[0], 0) > 0]
            n_only = [f for f in n if (nc - oc).get(f[0], 0) > 0]
            seen = Counter()
            for f in o_only:
                seen[f[0]] += 1
                if seen[f[0]] > (oc - nc)[f[0]]:
                    continue
                ll = [tile_point_to_lonlat(12, x, y, vx, vy, f[4]) for vx, vy in f[3]]
                outs = [v for v in ll if not clip.contains(Point(*v))]
                edge = min((clip.boundary.distance(Point(*v)) * DEG_M for v in ll), default=None)
                lon, lat = ll[0] if ll else (None, None)
                inside = bool(ll) and not outs   # wholly inside the clip
                dist = None if edge is None else round(edge)
                twin = any(g[1] == f[1] and g[2] == f[2] for g in n_only)
                (changed if twin else lost).append({"tile": f"12/{x}/{y}", "layer": f[1], "class": f[2].get("class"), "name": f[2].get("name"),
                                                    "first_vertex_lonlat": [round(lon, 5), round(lat, 5)] if ll else None, "wholly_inside_clip": inside,
                                                    "vertices_outside_clip": len(outs), "min_metres_to_clip_edge": dist})
                per_layer[f[1]]["changed_geometry" if twin else "lost"] += 1
            for f in n_only:
                if not any(g[1] == f[1] and g[2] == f[2] for g in o_only):
                    gained.append({"tile": f"12/{x}/{y}", "layer": f[1], "class": f[2].get("class"), "name": f[2].get("name")})
                    per_layer[f[1]]["new_only"] += 1
    # explained: some vertex lies outside the clip, or the feature comes within 2 km of the clip edge (edge effects: clipping, label grid, merging)
    truly = [f for f in lost + changed if f["wholly_inside_clip"] and (f["min_metres_to_clip_edge"] is None or f["min_metres_to_clip_edge"] > 2000)]
    near_edge = [f for f in lost + changed if f not in truly]
    report[name] = {"identical": same, "changed_geometry": len(changed), "lost": len(lost), "new_only": len(gained), "per_layer": {k: dict(v) for k, v in per_layer.items()},
                    "lost_examples": lost[:20], "changed_examples": changed[:20], "new_only_examples": gained[:20],
                    "lost_or_changed_inside_clip_near_edge": len(near_edge), "unexplained_inside_clip": len(truly), "unexplained_examples": truly[:20]}
    tests.append({"name": f"D1 {name}: old-vs-new z12 differences are clip-edge effects", "status": "PASS" if not truly else "NEEDS REVIEW",
                  "checked": len(lost) + len(changed), "failed": len(truly),
                  "detail": f"identical {same}, changed geometry {len(changed)}, lost {len(lost)}, new-only {len(gained)}, per layer {dict((k, dict(v)) for k, v in per_layer.items())}; unexplained {len(truly)}"})
(out / "old-new-z12-diff.json").write_text(json.dumps({"areas": report, "tests": tests}, indent=1, ensure_ascii=False, default=str))
for t in tests:
    print(t["status"], t["name"], t["checked"], t["failed"], t["detail"][:300])
