#!/usr/bin/env bash
# Build the real Bushehr vector tiles. Runs on a machine with internet (GitHub Actions).
#   Geofabrik Iran extract -> rectangle around the province -> Planetiler (OpenMapTiles) -> PMTiles
# Outputs in $OUT: bushehr.pmtiles, provenance.json, planetiler.log
# This script never clips with an unapproved boundary and never reads BOUNDARY_AUDIT_APPROVED.
set -Eeuo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
OUT="${OUT:-$DATA_DIR/tiles-cache}"
MAXZOOM="${MAXZOOM:-14}"
HEAP="${JAVA_HEAP:-8g}"
mkdir -p "$DATA_DIR" "$OUT" "$ROOT/tools"

echo "== bbox"
BBOX="$(python3 "$ROOT/scripts/street/province_bbox.py" --json "$OUT/bbox.json")"
echo "bbox W,S,E,N = $BBOX"

echo "== download Geofabrik Iran extract (checksum verified)"
DATA_DIR="$DATA_DIR" bash "$ROOT/scripts/download-iran-osm.sh"
PBF="$DATA_DIR/iran-latest.osm.pbf"

echo "== cut rectangle"
osmium extract --overwrite --strategy=smart --bbox="$BBOX" "$PBF" --output "$DATA_DIR/bushehr-bbox.osm.pbf"
ls -l "$DATA_DIR/bushehr-bbox.osm.pbf"
REPL=""
for key in header.option.osmosis_replication_timestamp header.option.timestamp; do
  REPL="$(osmium fileinfo -g "$key" "$PBF" 2>/dev/null || true)"
  [[ -n "$REPL" ]] && break
done
if [[ -z "$REPL" ]]; then REPL="$(osmium fileinfo -e -g data.timestamp.last "$DATA_DIR/bushehr-bbox.osm.pbf" 2>/dev/null || true)"; fi
echo "replication timestamp: ${REPL:-unknown}"

echo "== Planetiler"
PT_TAG="$(gh release view --repo onthegomap/planetiler --json tagName -q .tagName)"
gh release download "$PT_TAG" --repo onthegomap/planetiler --pattern planetiler.jar --dir "$ROOT/tools" --clobber
echo "planetiler $PT_TAG"
set +e
java -Xmx"$HEAP" -jar "$ROOT/tools/planetiler.jar" \
  --osm-path="$DATA_DIR/bushehr-bbox.osm.pbf" \
  --output="$OUT/bushehr.pmtiles" \
  --bounds="$BBOX" --maxzoom="$MAXZOOM" \
  --download --force --tmpdir="$DATA_DIR/planetiler-tmp" 2>&1 | tee "$OUT/planetiler.log"
rc=${PIPESTATUS[0]}
set -e
[[ $rc -eq 0 && -s "$OUT/bushehr.pmtiles" ]] || { echo "Planetiler failed ($rc)"; exit 1; }
ls -l "$OUT/bushehr.pmtiles"

python3 - "$OUT" "$BBOX" "$PT_TAG" "${REPL:-}" "$MAXZOOM" "$DATA_DIR" <<'PY'
import json, sys, datetime as dt
from pathlib import Path
out, bbox, tag, repl, maxzoom, data = sys.argv[1:7]
src = Path(data, "iran-latest.osm.pbf.source.txt")
info = dict(l.split("=", 1) for l in src.read_text().splitlines() if "=" in l) if src.is_file() else {}
w, s, e, n = map(float, bbox.split(","))
prov = {
    "pipeline": "scripts/street/build_tiles.sh",
    "osm_source": info.get("source"), "osm_url": info.get("url"), "osm_retrieved_utc": info.get("retrieved_utc"),
    "osm_provider_md5": info.get("provider_md5"), "osm_local_sha256": info.get("local_sha256"),
    "osm_replication_timestamp": repl or None,
    "data_date": (repl[:10] if repl else (info.get("retrieved_utc") or "")[:10]) or None,
    "cut": "rectangle (bbox of OSM candidate + OCHA reference + margin), not a boundary polygon",
    "bbox_wsen": [w, s, e, n], "tile_profile": "Planetiler default (OpenMapTiles schema)",
    "planetiler": tag, "maxzoom": int(maxzoom),
    "center": [51.1, 28.8], "center_zoom": 7,
    "font_stacks": [],
    "license": "ODbL-1.0; (c) OpenStreetMap contributors",
}
Path(out, "provenance.json").write_text(json.dumps(prov, indent=2, ensure_ascii=False))
print(json.dumps(prov, indent=2))
PY
