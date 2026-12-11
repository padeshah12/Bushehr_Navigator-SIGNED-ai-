#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
PBF="$DATA_DIR/iran-latest.osm.pbf"
URL="https://download.geofabrik.de/asia/iran-latest.osm.pbf"
mkdir -p "$DATA_DIR"
command -v curl >/dev/null || { echo "curl is required" >&2; exit 1; }
echo "Downloading Geofabrik Iran OSM extract (large file)..."
curl --fail --location --retry 3 --continue-at - "$URL" --output "$PBF"
echo "Downloaded: $PBF"
echo "Source: Geofabrik / OpenStreetMap contributors"
echo "Verify current provider terms, extract timestamp and checksum before production."
