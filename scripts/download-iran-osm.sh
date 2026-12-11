#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DATA_DIR="${DATA_DIR:-$ROOT/.map-data}"
PBF="$DATA_DIR/iran-latest.osm.pbf"
URL="https://download.geofabrik.de/asia/iran-latest.osm.pbf"
mkdir -p "$DATA_DIR"
for bin in curl md5sum sha256sum date; do command -v "$bin" >/dev/null || { echo "$bin is required" >&2; exit 1; }; done

echo "Downloading Geofabrik Iran OSM extract (approximately 220 MB; source is refreshed regularly)..."
curl --fail --location --retry 3 --continue-at - "$URL" --output "$PBF"

echo "Downloading the provider's MD5 checksum and verifying the extract..."
curl --fail --location --retry 3 "$URL.md5" --output "$PBF.md5"
(cd "$DATA_DIR" && md5sum --check "$(basename "$PBF").md5")

sha256sum "$PBF" > "$PBF.sha256"
{
  echo "source=Geofabrik Iran OSM PBF"
  echo "url=$URL"
  echo "retrieved_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "provider_md5=$(awk 'NR==1 {print $1}' "$PBF.md5")"
  echo "local_sha256=$(awk '{print $1}' "$PBF.sha256")"
  echo "license=Open Database License 1.0 (ODbL); attribution to OpenStreetMap contributors required"
} > "$PBF.source.txt"

echo "Verified download: $PBF"
echo "SHA-256: $(awk '{print $1}' "$PBF.sha256")"
echo "Keep the source, checksum, timestamp and ODbL attribution with every generated map release."
