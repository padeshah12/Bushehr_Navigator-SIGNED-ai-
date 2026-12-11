#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
BOUNDARY="${BUSHEHR_BOUNDARY_GEOJSON:-$ROOT/data/boundaries/bushehr-osm-admin4.geojson}"
REFERENCE="${BUSHEHR_REFERENCE_GEOJSON:-$ROOT/data/boundaries/ocha-bushehr-admin1.geojson}"
BUFFER_METERS="${BUFFER_METERS:-15000}"
PBF="$DATA_DIR/iran-latest.osm.pbf"
CLIPPED="$DATA_DIR/bushehr-buffered.osm.pbf"
OSMIUM_BOUNDARY="$DATA_DIR/bushehr-boundary-for-osmium.geojson"
MBTILES="$DATA_DIR/bushehr-street.mbtiles"
PMTILES="$DATA_DIR/bushehr-street.pmtiles"
PLANETILER_JAR="${PLANETILER_JAR:-$ROOT/tools/planetiler.jar}"
JAVA_HEAP="${JAVA_HEAP:-4g}"
fail() { echo "ERROR: $*" >&2; exit 1; }
for bin in osmium java pmtiles python3; do command -v "$bin" >/dev/null || fail "Missing required command: $bin"; done
[[ -s "$PBF" ]] || fail "Missing $PBF. Run scripts/download-iran-osm.sh first."
[[ -s "$BOUNDARY" ]] || fail "Missing province boundary GeoJSON: $BOUNDARY."
[[ -s "$REFERENCE" ]] || fail "Missing independent reference GeoJSON: $REFERENCE. Run scripts/fetch-boundary-sources.py first."
[[ -s "$ROOT/scripts/audit-bushehr-boundary.py" ]] || fail "Missing boundary audit script."
[[ -s "$PLANETILER_JAR" ]] || fail "Missing Planetiler JAR at $PLANETILER_JAR. See docs/OFFLINE_STREET_MAP.md."
mkdir -p "$DATA_DIR"

echo "[1/5] Select and normalize the Bushehr polygon"
python3 - "$BOUNDARY" "$OSMIUM_BOUNDARY" <<'PY'
import json, sys
from pathlib import Path
src, dst = map(Path, sys.argv[1:])
obj = json.loads(src.read_text(encoding="utf-8"))
features = obj.get("features", []) if obj.get("type") == "FeatureCollection" else ([obj] if obj.get("type") == "Feature" else [])
matches = []
for feature in features:
    props = feature.get("properties") or {}
    values = " ".join(str(v) for v in props.values()).casefold()
    iso = str(props.get("ISO3166-2", "")).upper()
    if feature.get("geometry") and (iso == "IR-06" or "bushehr" in values or "بوشهر" in values):
        matches.append(feature)
if len(matches) != 1:
    raise SystemExit(f"Expected exactly one Bushehr polygon feature; found {len(matches)}")
if matches[0]["geometry"].get("type") not in ("Polygon", "MultiPolygon"):
    raise SystemExit("Bushehr boundary geometry must be Polygon or MultiPolygon")
dst.write_text(json.dumps({"type":"FeatureCollection","features":[matches[0]]}, ensure_ascii=False), encoding="utf-8")
print("Selected one Bushehr polygon feature; original source remains unchanged.")
PY

echo "[2/5] Compare candidate boundary against independent reference"
python3 "$ROOT/scripts/audit-bushehr-boundary.py" --candidate "$BOUNDARY" --reference "$REFERENCE" --report "$DATA_DIR/bushehr-boundary-audit.json"
echo "Review $DATA_DIR/bushehr-boundary-audit.json."
[[ "${BOUNDARY_AUDIT_APPROVED:-NO}" == "YES" ]] || fail "Human approval required: inspect the audit report, then rerun with BOUNDARY_AUDIT_APPROVED=YES."

echo "[3/5] Extract province plus ${BUFFER_METERS} m buffer"
osmium extract --overwrite --strategy=smart --buffer="$BUFFER_METERS" --polygon="$OSMIUM_BOUNDARY" "$PBF" --output "$CLIPPED"

echo "[4/5] Generate vector MBTiles with Planetiler"
java -Xmx"$JAVA_HEAP" -jar "$PLANETILER_JAR" --osm-path="$CLIPPED" --output="$MBTILES"

echo "[5/5] Convert MBTiles to PMTiles"
pmtiles convert "$MBTILES" "$PMTILES"
pmtiles verify "$PMTILES"
echo "Street package ready: $PMTILES"
echo "Review coverage, rendering, attribution, licensing, size and device performance before release."
