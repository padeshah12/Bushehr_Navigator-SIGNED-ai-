#!/usr/bin/env python3
"""Assemble the installable package directory (manifest.json + tiles + styles + glyphs).

The manifest records what is TRUE about this package. The boundary is the client-decided OPERATIONAL
boundary from OSM relation 269575 ("operational-osm"): it is NOT official or legal, and this script never
sets "approved" or reads BOUNDARY_AUDIT_APPROVED. `redistributionReviewed` stays false until a licence review is recorded.
"""
import argparse
import datetime as dt
import hashlib
import json
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from pmtiles_reader import PMTiles  # noqa: E402


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tiles", required=True)
    ap.add_argument("--styles", required=True, help="dir with style-light.json and style-dark.json")
    ap.add_argument("--glyphs", required=True, help="dir with flat glyph-*.pbf files")
    ap.add_argument("--provenance", required=True, help="JSON written by the tile build")
    ap.add_argument("--out", required=True)
    ap.add_argument("--package-id", default="bushehr-street")
    ap.add_argument("--places", help="places.jsonl built by build_places.sh (OSM-derived search records)")
    a = ap.parse_args()

    prov = json.loads(Path(a.provenance).read_text(encoding="utf-8"))
    out = Path(a.out) / a.package_id
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)

    shutil.copy2(a.tiles, out / "tiles.pmtiles")
    for name in ("style-light.json", "style-dark.json"):
        shutil.copy2(Path(a.styles) / name, out / name)
    glyph_files = sorted(Path(a.glyphs).glob("glyph-*.pbf"))
    if not glyph_files:
        sys.exit("no glyph files: labels would need the network")
    for g in glyph_files:
        shutil.copy2(g, out / g.name)

    pm = PMTiles(out / "tiles.pmtiles")
    w, s, e, n = pm.bounds
    if pm.tile_type != 1:
        sys.exit("tiles are not MVT")
    bbox_center = prov.get("center") or [(w + e) / 2, (s + n) / 2]
    now = dt.datetime.now(dt.timezone.utc)
    data_date = prov.get("data_date") or now.date().isoformat()
    places_layer = {"status": "not-included"}
    if a.places:
        shutil.copyfile(a.places, out / "places.jsonl")
        n_places = sum(1 for _ in open(out / "places.jsonl", encoding="utf-8"))
        places_layer = {"status": "included", "file": "places.jsonl", "sha256": sha256(out / "places.jsonl"),
                        "format": "jsonl", "records": n_places,
                        "note": "OSM named objects inside the operational boundary; each record carries its OSM id"}
    manifest = {
        "schemaVersion": 1,
        "packageId": a.package_id,
        "name": "Bushehr province street map",
        "nameFa": "نقشهٔ خیابانی استان بوشهر",
        "version": int(now.strftime("%y%m%d%H")),
        "dataDate": data_date,
        "createdAt": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "kind": "street",
        "coverage": {
            "kind": "province",
            "description": (
                "OpenStreetMap vector tiles (OpenMapTiles schema) clipped to the OSM-based operational "
                "boundary of Bushehr province plus a 3 km margin."
            ),
        },
        "bounds": [round(w, 7), round(s, 7), round(e, 7), round(n, 7)],
        "center": [round(bbox_center[0], 5), round(bbox_center[1], 5), prov.get("center_zoom", 8)],
        "tiles": {
            "file": "tiles.pmtiles",
            "format": "pmtiles",
            "tileType": "mvt",
            "sizeBytes": (out / "tiles.pmtiles").stat().st_size,
            "sha256": sha256(out / "tiles.pmtiles"),
            "minZoom": pm.min_zoom,
            "maxZoom": pm.max_zoom,
        },
        "styles": {
            "light": {"file": "style-light.json", "sha256": sha256(out / "style-light.json")},
            "dark": {"file": "style-dark.json", "sha256": sha256(out / "style-dark.json")},
        },
        "glyphs": {
            "fontStacks": prov.get("font_stacks", []),
            "files": [{"file": g.name, "sha256": sha256(out / g.name)} for g in glyph_files],
        },
        "boundary": {
            "status": "operational-osm",
            "source": (lambda r: f"OpenStreetMap relation {r['id']} v{r['version']} ({r['timestamp']}); "
                                 f"Geofabrik Iran snapshot retrieved {prov['boundary']['osm_source_snapshot']['retrieved_utc']}; "
                                 f"geometry sha256 {prov['boundary']['files']['osm-boundary-269575.geojson']}")(prov["boundary"]["checks"]["relation"]),
            "auditReport": "docs/BOUNDARY_QA.md",
            "note": "Operational boundary based on OSM relation 269575, chosen by the project client on 2026-12-14. "
                    "Not an official or legal boundary. Tiles are clipped to this polygon plus a 3 km margin.",
        },
        "license": {
            "dataLicense": "ODbL-1.0",
            "attribution": "© OpenStreetMap contributors · © OpenMapTiles",
            "redistributionReviewed": False,
        },
        "layers": {
            "places": places_layer,
            "roads": {"status": "not-included"},
            "routingGraph": {"status": "not-included"},
        },
        "generator": {"name": "scripts/street/assemble_package.py", "version": "1", "source": prov},
    }
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    pm.close()
    total = sum(p.stat().st_size for p in out.iterdir())
    print(f"package {out} : {len(glyph_files)} glyph files, tiles {manifest['tiles']['sizeBytes']} B, total {total} B")


if __name__ == "__main__":
    main()
