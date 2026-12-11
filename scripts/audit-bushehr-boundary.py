#!/usr/bin/env python3
"""Compare two Bushehr Province boundary GeoJSONs without silently editing either."""
import argparse, json, re, sys
from pathlib import Path

try:
    from shapely.geometry import shape
    from shapely.ops import transform
    from pyproj import Transformer
except ImportError:
    raise SystemExit("Install dependencies: python -m pip install 'shapely>=2,<3' 'pyproj>=3.6'")

NAMES = ("bushehr", "بوشهر", "bušehr", "bushire")

def load_province(path):
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    features = data.get("features", []) if data.get("type") == "FeatureCollection" else [data]
    matches = []
    for feature in features:
        props = feature.get("properties") or {}
        haystack = " ".join(str(v) for v in props.values()).casefold()
        if any(n in haystack for n in NAMES) and feature.get("geometry"):
            matches.append((props, shape(feature["geometry"])))
    if len(matches) != 1:
        raise ValueError(f"{path}: expected exactly one Bushehr feature, found {len(matches)}. Filter the file to one feature.")
    props, geom = matches[0]
    if geom.is_empty:
        raise ValueError(f"{path}: empty geometry")
    return props, geom

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--candidate", required=True, help="Boundary proposed for production")
    ap.add_argument("--reference", required=True, help="Independent reference boundary (e.g. OCHA COD-AB)")
    ap.add_argument("--report", default="bushehr-boundary-audit.json")
    args = ap.parse_args()
    cp, cg = load_province(args.candidate)
    rp, rg = load_province(args.reference)
    to_m = Transformer.from_crs("EPSG:4326", "EPSG:32639", always_xy=True).transform
    cm, rm = transform(to_m, cg), transform(to_m, rg)
    union = cm.union(rm)
    sym = cm.symmetric_difference(rm)
    report = {
        "candidate_properties": cp,
        "reference_properties": rp,
        "candidate": {"geometry_type": cg.geom_type, "valid": cg.is_valid, "validity_reason": __import__("shapely").is_valid_reason(cg), "parts": len(cg.geoms) if hasattr(cg, "geoms") else 1, "area_km2": round(cm.area / 1e6, 3), "bounds_lonlat": list(cg.bounds)},
        "reference": {"geometry_type": rg.geom_type, "valid": rg.is_valid, "validity_reason": __import__("shapely").is_valid_reason(rg), "parts": len(rg.geoms) if hasattr(rg, "geoms") else 1, "area_km2": round(rm.area / 1e6, 3), "bounds_lonlat": list(rg.bounds)},
        "comparison": {"symmetric_difference_km2": round(sym.area / 1e6, 3), "symmetric_difference_pct_of_union": round(100 * sym.area / union.area, 4) if union.area else None, "hausdorff_distance_m": round(cm.hausdorff_distance(rm), 2), "intersection_over_union": round(cm.intersection(rm).area / union.area, 6) if union.area else None},
        "warning": "This is a geometric comparison, not a legal boundary determination or satellite validation. Differences must be reviewed against authoritative records and dated imagery."
    }
    Path(args.report).write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    if not cg.is_valid or not rg.is_valid:
        return 2
    return 0

if __name__ == "__main__":
    sys.exit(main())
