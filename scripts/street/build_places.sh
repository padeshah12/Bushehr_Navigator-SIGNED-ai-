#!/usr/bin/env bash
# Place records (search / saved / explore) from the SAME Geofabrik snapshot and the SAME operational boundary
# as the tiles. Does not read or set BOUNDARY_AUDIT_APPROVED and does not call the boundary "approved".
set -Eeuo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
B="${BOUNDARY_DIR:-$DATA_DIR/tiles-cache/boundary}"
OUT="${OUT:-$ROOT/dist/places}"
PBF="$DATA_DIR/iran-latest.osm.pbf"
mkdir -p "$OUT" "$DATA_DIR/places-work"
W="$DATA_DIR/places-work"

[[ -s "$PBF" ]] || { echo "missing snapshot $PBF"; exit 1; }
want=$(python3 -c "import json;print(json.load(open('$B/boundary-meta.json'))['osm_source_snapshot']['pbf_sha256'])")
have=$(sha256sum "$PBF" | cut -d' ' -f1)
echo "tiles were built from snapshot $want; places use $have" | tee "$OUT/snapshot.txt"
[[ "$want" == "$have" ]] || { echo "SNAPSHOT MISMATCH"; exit 1; }

osmium extract --overwrite --strategy=smart -p "$B/boundary-clip.poly" "$PBF" -o "$W/clip.osm.pbf"
osmium tags-filter --overwrite "$W/clip.osm.pbf" nwr/place nwr/amenity nwr/shop nwr/tourism nwr/leisure \
  nwr/healthcare nwr/emergency nwr/public_transport nwr/railway nwr/aeroway nwr/office nwr/craft w/highway -o "$W/filtered.osm.pbf"
osmium export --overwrite --geometry-types=point,linestring,polygon --add-unique-id=type_id \
  --output-format=geojsonseq "$W/filtered.osm.pbf" -o "$W/features.geojsonseq"
python3 "$ROOT/scripts/test-convert-osm-places.py"
python3 "$ROOT/scripts/convert-osm-places.py" --input "$W/features.geojsonseq" \
  --boundary "$B/boundary-core.geojson" --output "$OUT/places.jsonl" | tee "$OUT/convert.log"
python3 "$ROOT/scripts/street/verify_places.py" --places "$OUT/places.jsonl" --pbf "$W/clip.osm.pbf" --report "$OUT/places-report"
