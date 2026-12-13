#!/usr/bin/env python3
"""Verify an assembled street package against real content expectations and write a report.

Hard failures exit non-zero. Nothing is rounded up: counts come from decoding actual tiles.
"""
import argparse
import hashlib
import json
import re
import statistics
import sys
import time
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles, decode_mvt, lonlat_to_tile, tileid_to_zxy  # noqa: E402

# Cities that exist in Bushehr province. A real province package must have tiles at all of them.
CITY_POINTS = {
    "Bushehr": (50.8386, 28.9684), "Borazjan": (51.2166, 29.2667), "Kangan": (52.0632, 27.8375),
    "Asaluyeh": (52.6119, 27.4767), "Genaveh": (50.5170, 29.5780), "Khormoj": (51.3908, 28.6563),
    "Dayyer": (51.9380, 27.8420), "Jam": (52.3250, 27.8260), "Deylam": (50.1650, 30.0860),
    "Kharg Island": (50.3190, 29.2590),
}
PERSIAN = re.compile(r"[؀-ۿ]")
REMOTE = re.compile(r"(?i)\b(https?|wss?|ftp)://")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("package", help="package directory containing manifest.json")
    ap.add_argument("--report", required=True, help="output basename (writes .json and .md)")
    a = ap.parse_args()
    pkg = Path(a.package)
    fails, notes = [], []

    def need(cond, message):
        if not cond:
            fails.append(message)
        return cond

    manifest = json.loads((pkg / "manifest.json").read_text(encoding="utf-8"))

    # ---- files and checksums
    files = [manifest["tiles"]] + list(manifest["styles"].values()) + manifest["glyphs"]["files"]
    for spec in files:
        p = pkg / spec["file"]
        if need(p.is_file(), f"missing {spec['file']}"):
            need(sha256(p) == spec["sha256"], f"checksum mismatch {spec['file']}")
    need((pkg / "tiles.pmtiles").stat().st_size == manifest["tiles"]["sizeBytes"], "tiles size differs from manifest")

    # ---- styles are offline and consistent with the glyph set
    glyph_names = {g["file"] for g in manifest["glyphs"]["files"]}
    for theme in ("light", "dark"):
        text = (pkg / manifest["styles"][theme]["file"]).read_text(encoding="utf-8")
        need(not REMOTE.search(text), f"{theme} style references the network")
        style = json.loads(text)
        stacks = set()
        for layer in style["layers"]:
            font = layer.get("layout", {}).get("text-font")
            if font:
                stacks.add("-".join(font) if isinstance(font, list) else font)
        for stack in sorted(stacks):
            for rng in ("0-255", "1536-1791", "65024-65279"):
                need(f"glyph-{stack}-{rng}.pbf" in glyph_names, f"{theme}: glyph range {rng} missing for {stack}")
        used_layers = {l.get("source-layer") for l in style["layers"] if l.get("source-layer")}
        notes.append(f"{theme} style: {len(style['layers'])} layers, source-layers {sorted(used_layers)}")

    # ---- archive
    t0 = time.perf_counter()
    pm = PMTiles(pkg / "tiles.pmtiles")
    meta = pm.metadata()
    open_ms = (time.perf_counter() - t0) * 1000
    need(pm.tile_type == 1, "not MVT")
    need(pm.max_zoom >= 13, f"max zoom {pm.max_zoom} is too low for street detail")
    need((pm.min_zoom, pm.max_zoom) == (manifest["tiles"]["minZoom"], manifest["tiles"]["maxZoom"]), "zoom differs from manifest")

    per_zoom, sizes_top = Counter(), []
    for tid, off, ln in pm.walk():
        zz, _, _ = tileid_to_zxy(tid)
        per_zoom[zz] += 1
        if zz == pm.max_zoom:
            sizes_top.append(ln)
    total_tiles = sum(per_zoom.values())

    # ---- every listed city must have tiles all the way down
    city_rows = {}
    layer_hits = Counter()
    for name, (lon, lat) in CITY_POINTS.items():
        row = {}
        for zoom in (8, 12, pm.max_zoom):
            x, y = lonlat_to_tile(lon, lat, zoom)
            tile = pm.get_tile(zoom, x, y)
            if tile is None:
                row[f"z{zoom}"] = None
                need(False, f"{name}: no tile at z{zoom} ({x},{y})")
                continue
            layers = decode_mvt(tile)
            row[f"z{zoom}"] = {k: len(v) for k, v in sorted(layers.items())}
            if zoom == pm.max_zoom:
                for k, v in layers.items():
                    layer_hits[k] += len(v)
        city_rows[name] = row

    for layer in ("transportation", "transportation_name", "water", "place", "building", "landcover"):
        need(layer_hits[layer] > 0 or layer == "landcover", f"layer '{layer}' empty at city tiles z{pm.max_zoom}")
    need(sum(city_rows[c].get(f"z{pm.max_zoom}", {}) and city_rows[c][f"z{pm.max_zoom}"].get("transportation", 0)
             for c in ("Bushehr", "Borazjan", "Kangan", "Genaveh")) > 50, "too few roads in the four main cities")

    # ---- places across the province at z10
    w, s, e, n = pm.bounds
    x0, y1 = lonlat_to_tile(w, s, 10)
    x1, y0 = lonlat_to_tile(e, n, 10)
    places, road_names, road_classes = {}, set(), Counter()
    tiles_seen = 0
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            tile = pm.get_tile(10, x, y)
            if tile is None:
                continue
            tiles_seen += 1
            layers = decode_mvt(tile)
            for f in layers.get("place", []):
                p = f["props"]
                key = (p.get("class"), p.get("name"), p.get("name_en"))
                places[key] = p
            for f in layers.get("transportation", []):
                road_classes[f["props"].get("class")] += 1
    by_class = Counter(k[0] for k in places)
    names = [k[1] for k in places if k[1]]
    persian = sum(1 for n_ in names if PERSIAN.search(n_))
    with_en = sum(1 for k in places if k[2])
    need(by_class.get("city", 0) + by_class.get("town", 0) >= 20, f"only {by_class.get('city', 0)} cities and {by_class.get('town', 0)} towns at z10")
    need(by_class.get("village", 0) >= 50, f"only {by_class.get('village', 0)} villages at z10")
    need(names and persian / len(names) >= 0.7, "Persian names are missing from most places")
    need(any("بوشهر" in n_ for n_ in names), "city of Bushehr not found by its Persian name")
    need(any(k[2] and "Bushehr" in k[2] for k in places), "English name for Bushehr not found")
    need(road_classes.get("motorway", 0) + road_classes.get("trunk", 0) + road_classes.get("primary", 0) > 0, "no main roads")

    # ---- load speed and tile weight at the deepest zoom (sampled)
    sample = []
    for name, (lon, lat) in CITY_POINTS.items():
        x, y = lonlat_to_tile(lon, lat, pm.max_zoom)
        for dx in range(-2, 3):
            for dy in range(-2, 3):
                sample.append((pm.max_zoom, x + dx, y + dy))
    t0 = time.perf_counter()
    got = [pm.get_raw(*t) for t in sample]
    read_ms = (time.perf_counter() - t0) * 1000
    present = [len(g) for g in got if g]
    sizes_top.sort()
    pm.close()

    report = {
        "ok": not fails,
        "failures": fails,
        "notes": notes,
        "package": {
            "id": manifest["packageId"], "version": manifest["version"], "dataDate": manifest["dataDate"],
            "bounds": manifest["bounds"], "zoom": [manifest["tiles"]["minZoom"], manifest["tiles"]["maxZoom"]],
            "tilesMB": round(manifest["tiles"]["sizeBytes"] / 1e6, 2),
            "glyphFiles": len(manifest["glyphs"]["files"]),
            "glyphsMB": round(sum((pkg / g["file"]).stat().st_size for g in manifest["glyphs"]["files"]) / 1e6, 2),
            "totalMB": round(sum(p.stat().st_size for p in pkg.iterdir()) / 1e6, 2),
            "readiness": "BOUNDARY_UNAPPROVED (boundary status in manifest: " + manifest["boundary"]["status"] + ")",
        },
        "archive": {"tiles": total_tiles, "tilesPerZoom": dict(sorted(per_zoom.items())), "openMs": round(open_ms, 1),
                    "metadataName": meta.get("name"), "metadataVectorLayers": [v["id"] for v in meta.get("vector_layers", [])]},
        "topZoomTileBytes": ({"count": len(sizes_top), "mean": round(statistics.mean(sizes_top)),
                              "p95": sizes_top[int(len(sizes_top) * 0.95)], "max": sizes_top[-1]} if sizes_top else None),
        "sampleReadMs": {"tiles": len(sample), "present": len(present), "totalMs": round(read_ms, 1)},
        "cities": city_rows,
        "places": {"tilesScannedZ10": tiles_seen, "byClass": dict(by_class), "withPersianName": persian,
                   "namedPlaces": len(names), "withEnglishName": with_en,
                   "examples": sorted({k[1] for k in places if k[0] in ("city", "town") and k[1]})[:40],
                   "namePairs": sorted({(k[1], k[2]) for k in places if k[0] in ("city", "town") and k[1]})[:40]},
        "roads": dict(road_classes),
    }
    base = Path(a.report)
    base.parent.mkdir(parents=True, exist_ok=True)
    base.with_suffix(".json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    md = [f"# Bushehr street package report", "",
          f"- result: **{'PASS' if report['ok'] else 'FAIL'}**",
          f"- tiles: {total_tiles} (zoom {pm.min_zoom}-{pm.max_zoom}), archive {report['package']['tilesMB']} MB, "
          f"glyphs {report['package']['glyphsMB']} MB, package total {report['package']['totalMB']} MB",
          f"- bounds W,S,E,N: {manifest['bounds']}",
          f"- places at z10: {dict(by_class)}; Persian names {persian}/{len(names)}; English names {with_en}",
          f"- top-zoom tile bytes: {report['topZoomTileBytes']}",
          f"- sample read: {report['sampleReadMs']}", f"- archive open: {open_ms:.1f} ms", ""]
    if fails:
        md += ["## Failures"] + [f"- {f}" for f in fails]
    base.with_suffix(".md").write_text("\n".join(md), encoding="utf-8")
    print("\n".join(md))
    sys.exit(1 if fails else 0)


if __name__ == "__main__":
    main()
