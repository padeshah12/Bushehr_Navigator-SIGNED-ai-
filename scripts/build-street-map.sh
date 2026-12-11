#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
BOUNDARY="${BUSHEHR_BOUNDARY_GEOJSON:-$ROOT/data/boundaries/osm-bushehr-admin1.geojson}"
REFERENCE="${BUSHEHR_REFERENCE_GEOJSON:-$ROOT/data/boundaries/ocha-bushehr-admin1.geojson}"
BUFFER_METERS="${BUFFER_METERS:-15000}"
PBF="$DATA_DIR/iran-latest.osm.pbf"
CLIPPED="$DATA_DIR/bushehr-buffered.osm.pbf"
MBTILES="$DATA_DIR/bushehr-street.mbtiles"
PMTILES="$DATA_DIR/bushehr-street.pmtiles"
PLANETILER_JAR="${PLANETILER_JAR:-$ROOT/tools/planetiler.jar}"
JAVA_HEAP="${JAVA_HEAP:-4g}"
fail() { echo "ERROR: $*" >&2; exit 1; }
for bin in osmium java pmtiles; do command -v "$bin" >/dev/null || fail "Missing required command: $bin"; done
[[ -s "$PBF" ]] || fail "Missing $PBF. Run scripts/download-iran-osm.sh first."
[[ -s "$BOUNDARY" ]] || fail "Missing province boundary GeoJSON: $BOUNDARY."
[[ -s "$REFERENCE" ]] || fail "Missing independent reference GeoJSON: $REFERENCE. See docs/BOUNDARY_QA.md."
[[ -s "$ROOT/scripts/audit-bushehr-boundary.py" ]] || fail "Missing boundary audit script."
[[ -s "$PLANETILER_JAR" ]] || fail "Missing Planetiler JAR at $PLANETILER_JAR. See docs/OFFLINE_STREET_MAP.md."
mkdir -p "$DATA_DIR"
echo "[1/4] Validate boundary GeoJSON"
python3 - "$BOUNDARY" <<'PY'
import json, sys
from pathlib import Path
p = Path(sys.argv[1])
data = json.loads(p.read_text(encoding="utf-8"))
t = data.get("type")
if t not in ("Feature", "FeatureCollection", "Polygon", "MultiPolygon"):
    raise SystemExit("Boundary must be GeoJSON Feature, FeatureCollection, Polygon or MultiPolygon")
if t == "Feature" and not data.get("geometry"):
    raise SystemExit("Feature has no geometry")
if t == "FeatureCollection" and not data.get("features"):
    raise SystemExit("FeatureCollection is empty")
print("GeoJSON structure OK; verify that it is the official Bushehr Province boundary.")
PY
echo "[2/5] Compare candidate boundary against independent reference"
python3 "$ROOT/scripts/audit-bushehr-boundary.py" --candidate "$BOUNDARY" --reference "$REFERENCE" --report "$DATA_DIR/bushehr-boundary-audit.json"
echo "Review $DATA_DIR/bushehr-boundary-audit.json."
[[ "${BOUNDARY_AUDIT_APPROVED:-NO}" == "YES" ]] || fail "Human approval required: inspect the audit report, then rerun with BOUNDARY_AUDIT_APPROVED=YES."
echo "[3/5] Extract province plus ${BUFFER_METERS} m buffer"
osmium extract --overwrite --strategy=smart --buffer="$BUFFER_METERS" --polygon="$BOUNDARY" "$PBF" --output "$CLIPPED"
echo "[4/5] Generate vector MBTiles with Planetiler"
java -Xmx"$JAVA_HEAP" -jar "$PLANETILER_JAR" --osm-path="$CLIPPED" --output="$MBTILES"
echo "[5/5] Convert MBTiles to PMTiles"
pmtiles convert "$MBTILES" "$PMTILES"
pmtiles verify "$PMTILES"
echo "Street package ready: $PMTILES"
echo "Review coverage, rendering, attribution, licensing, size and device performance before release."
