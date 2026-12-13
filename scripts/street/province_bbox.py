#!/usr/bin/env python3
"""Print the clipping rectangle for the street package: W,S,E,N.

The rectangle is the bounding box of BOTH province boundary sources plus a margin. It is a plain
rectangle on purpose: the OSM and OCHA boundaries disagree by ~8% and no boundary has been
approved, so no polygon is used to cut data. Whoever approves a boundary later can still choose
a polygon; this package already contains everything around it.
"""
import argparse
import json
from pathlib import Path


def coords(geometry):
    kind, c = geometry["type"], geometry["coordinates"]
    polygons = [c] if kind == "Polygon" else c
    for polygon in polygons:
        for ring in polygon:
            for x, y, *_ in ring:
                yield x, y


def bbox_of(path):
    obj = json.loads(Path(path).read_text(encoding="utf-8"))
    feats = obj["features"] if obj.get("type") == "FeatureCollection" else [obj]
    pts = [p for f in feats if f.get("geometry") for p in coords(f["geometry"])]
    xs, ys = [p[0] for p in pts], [p[1] for p in pts]
    return min(xs), min(ys), max(xs), max(ys)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--candidate", default="data/boundaries/bushehr-osm-admin4.geojson")
    ap.add_argument("--reference", default="data/boundaries/ocha-bushehr-admin1.geojson")
    ap.add_argument("--margin", type=float, default=0.2, help="degrees added on every side")
    ap.add_argument("--json", help="also write details here")
    a = ap.parse_args()
    boxes = {"osm-candidate": bbox_of(a.candidate)}
    if Path(a.reference).is_file():
        boxes["ocha-reference"] = bbox_of(a.reference)
    w = min(b[0] for b in boxes.values()) - a.margin
    s = min(b[1] for b in boxes.values()) - a.margin
    e = max(b[2] for b in boxes.values()) + a.margin
    n = max(b[3] for b in boxes.values()) + a.margin
    rect = [round(v, 4) for v in (w, s, e, n)]
    if a.json:
        Path(a.json).write_text(json.dumps({"bbox": rect, "margin_degrees": a.margin, "sources": boxes}, indent=2))
    print(",".join(str(v) for v in rect))


if __name__ == "__main__":
    main()
