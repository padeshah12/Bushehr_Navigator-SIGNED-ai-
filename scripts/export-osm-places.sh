#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
INPUT_PBF="${1:-$DATA_DIR/bushehr-buffered.osm.pbf}"
FILTERED_PBF="$DATA_DIR/bushehr-place-features.osm.pbf"
GEOJSONSEQ="$DATA_DIR/bushehr-place-features.geojsonseq"
OUTPUT_JSONL="${2:-$DATA_DIR/bushehr-places.jsonl}"
BOUNDARY="${BUSHEHR_BOUNDARY_GEOJSON:-$ROOT/data/boundaries/bushehr-osm-admin4.geojson}"

fail() { echo "ERROR: $*" >&2; exit 1; }

[[ "${BOUNDARY_AUDIT_APPROVED:-NO}" == "YES" ]] || fail "Human boundary review is required. Set BOUNDARY_AUDIT_APPROVED=YES only after reviewing docs/BOUNDARY_QA.md and the audit report."
[[ -s "$INPUT_PBF" ]] || fail "Missing input PBF: $INPUT_PBF"
[[ -s "$BOUNDARY" ]] || fail "Missing approved province boundary: $BOUNDARY"
command -v osmium >/dev/null || fail "osmium-tool is required"
command -v python3 >/dev/null || fail "python3 is required"

mkdir -p "$DATA_DIR"

echo "[1/3] Filter named places, amenities, shops, services and named roads"
osmium tags-filter --overwrite "$INPUT_PBF" \
  nwr/place \
  nwr/amenity \
  nwr/shop \
  nwr/tourism \
  nwr/leisure \
  nwr/healthcare \
  nwr/emergency \
  nwr/public_transport \
  nwr/railway \
  nwr/aeroway \
  nwr/office \
  nwr/craft \
  w/highway \
  -o "$FILTERED_PBF"

echo "[2/3] Export tagged geometries as streaming GeoJSON Text Sequence"
osmium export --overwrite \
  --geometry-types=point,linestring,polygon \
  --add-unique-id=type_id \
  --output-format=geojsonseq \
  "$FILTERED_PBF" -o "$GEOJSONSEQ"

echo "[3/3] Normalize names, classify records and clip to the reviewed province boundary"
python3 "$ROOT/scripts/convert-osm-places.py" \
  --input "$GEOJSONSEQ" \
  --boundary "$BOUNDARY" \
  --output "$OUTPUT_JSONL"

echo "Place dataset ready: $OUTPUT_JSONL"
echo "Source: OpenStreetMap contributors; ODbL-1.0. Preserve attribution and comply with share-alike obligations."
