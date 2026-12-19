#!/usr/bin/env bash
# R1b: routing graph (Valhalla tiles) from the audited Geofabrik snapshot. CI only.
# Usage: build_graph.sh NAME MINLON MINLAT MAXLON MAXLAT
#        build_graph.sh NAME --poly AREA.geojson     (province graph: extract by polygon instead of a box)
# The routing graph is NOT PMTiles: it is built from raw OSM (ways, restrictions, oneway, access, roundabouts).
set -Eeuo pipefail
NAME=$1
if [[ "${2:-}" == "--poly" ]]; then POLY=$3; BBOX="polygon:$(basename "$3")"; else POLY=""; BBOX="$2,$3,$4,$5"; fi
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PBF="${PBF:-$ROOT/.map-data/iran-latest.osm.pbf}"
OUT="${OUT:-$ROOT/dist/routing/$NAME}"
VER="${VALHALLA_VERSION:-3.9.1}"
VENV="${VENV:-$ROOT/.venv-valhalla}"
rm -rf "$OUT"; mkdir -p "$OUT/tiles"
METRICS="$OUT/metrics.tsv"; : > "$METRICS"

sha=$(sha256sum "$PBF" | cut -d' ' -f1)
[[ "$sha" == 2b5fb467* && "$sha" == *ad4389 ]] || { echo "SNAPSHOT MISMATCH: $sha"; exit 1; }
echo "snapshot sha256 $sha" | tee "$OUT/snapshot.txt"

if [[ ! -x "$VENV/bin/python" ]]; then python3 -m venv "$VENV"; "$VENV/bin/pip" -q install "pyvalhalla==$VER"; fi
VBIN="$("$VENV/bin/python" -c 'import valhalla,os;print(os.path.join(os.path.dirname(valhalla.__file__),"bin"))')"
ls -l "$VBIN" | tee "$OUT/valhalla-bin.txt"
VH() { local exe=$1; shift; if [[ -x "$VBIN/$exe" ]]; then "$VBIN/$exe" "$@"; else "$VENV/bin/python" -m valhalla "$exe" "$@"; fi; }
echo "pyvalhalla: $("$VENV/bin/pip" show pyvalhalla | grep -E '^Version')" | tee "$OUT/tooling.txt"

timed() {  # timed LABEL cmd... -> records wall seconds and peak RSS (kB) of the command
  local label=$1; shift
  local rc=0
  /usr/bin/time -f "%e\t%M" -o "$OUT/.t" "$@" || rc=$?
  printf '%s\t%s\texit=%s\n' "$label" "$(tail -1 "$OUT/.t")" "$rc" >> "$METRICS"
  return $rc
}

if [[ -n "$POLY" ]]; then
  timed extract osmium extract --overwrite -p "$POLY" --strategy=complete_ways "$PBF" -o "$OUT/area.osm.pbf"
else
  timed extract osmium extract --overwrite -b "$BBOX" --strategy=complete_ways "$PBF" -o "$OUT/area.osm.pbf"
fi
{
  echo "bbox(minlon,minlat,maxlon,maxlat) $BBOX"
  osmium fileinfo -e "$OUT/area.osm.pbf" | grep -E 'Number of (nodes|ways|relations)|File:' || true
  echo "restriction relations in extract: $(osmium tags-filter "$OUT/area.osm.pbf" r/type=restriction -f opl 2>/dev/null | grep -c '^r' || true)"
  echo "roundabout ways in extract:       $(osmium tags-filter "$OUT/area.osm.pbf" w/junction=roundabout -f opl 2>/dev/null | grep -c '^w' || true)"
  echo "oneway=yes ways:                  $(osmium tags-filter "$OUT/area.osm.pbf" w/oneway=yes -f opl 2>/dev/null | grep -c '^w' || true)"
  echo "all highways:                     $(osmium tags-filter "$OUT/area.osm.pbf" w/highway -f opl 2>/dev/null | grep -c '^w' || true)"
} | tee "$OUT/extract-facts.txt"

# Base config from the tool itself; only paths are patched.
if [[ -x "$VENV/bin/valhalla_build_config" ]]; then BC=("$VENV/bin/valhalla_build_config"); else BC=("$VENV/bin/python" -m valhalla.valhalla_build_config); fi
"${BC[@]}" > "$OUT/base.json" 2> "$OUT/build_config.err" || { echo "valhalla_build_config failed:"; cat "$OUT/build_config.err"; ls "$("$VENV/bin/python" -c 'import valhalla,os;print(os.path.dirname(valhalla.__file__))')"; exit 1; }
python3 - "$OUT" <<'PY'
import json, sys
out = sys.argv[1]
c = json.load(open(f"{out}/base.json"))
m = c["mjolnir"]
m["tile_dir"] = f"{out}/tiles"
m["tile_extract"] = f"{out}/tiles.tar"
m["admin"] = f"{out}/admins.sqlite"
m.pop("timezone", None)
m["concurrency"] = 2
json.dump(c, open(f"{out}/build-config.json", "w"), indent=1)
# device config: same content, placeholders instead of CI paths, no admin/timezone files, no network keys
d = json.loads(json.dumps(c))
dm = d["mjolnir"]
dm["tile_dir"] = "@TILES_DIR@"; dm["tile_extract"] = "@TILES_TAR@"
dm.pop("admin", None); dm.pop("timezone", None); dm.pop("tile_url", None); dm.pop("tile_url_gz", None)
json.dump(d, open(f"{out}/valhalla-device-template.json", "w"), indent=1)
print("config keys:", sorted(c.keys()))
PY

# admin database (country / driving side) from the OSM boundaries that are inside the extract; optional
if VH valhalla_build_admins -c "$OUT/build-config.json" "$OUT/area.osm.pbf" > "$OUT/admins.log" 2>&1; then echo "admins: built ($(stat -c %s "$OUT/admins.sqlite" 2>/dev/null || echo 0) bytes)"; else echo "admins: FAILED (non-fatal, see admins.log)"; tail -8 "$OUT/admins.log"; fi
if [[ ! -s "$OUT/admins.sqlite" ]]; then
  echo "no admin database: building the graph without it (country / driving-side defaults come from the tool)"
  python3 - "$OUT" <<'PY'
import json, sys
p = sys.argv[1] + "/build-config.json"; c = json.load(open(p)); c["mjolnir"].pop("admin", None); json.dump(c, open(p, "w"), indent=1)
PY
fi

timed build_tiles bash -c "'$VBIN/valhalla_build_tiles' -c '$OUT/build-config.json' '$OUT/area.osm.pbf' > '$OUT/build_tiles.log' 2>&1" || { echo "BUILD_TILES FAILED:"; tail -40 "$OUT/build_tiles.log"; exit 1; }
tail -5 "$OUT/build_tiles.log"
( cd "$OUT/tiles" && find . -type f -name '*.gph' | sed 's|^\./||' | sort -n | tar cf "$OUT/tiles.tar" --no-recursion -T - )
python3 - "$OUT" <<'PY'
import os, sys, json, gzip, shutil
out = sys.argv[1]
n = sum(1 for _, _, fs in os.walk(f"{out}/tiles") for f in fs if f.endswith(".gph"))
tar = os.path.getsize(f"{out}/tiles.tar")
with open(f"{out}/tiles.tar", "rb") as f, gzip.open(f"{out}/tiles.tar.gz", "wb", 9) as g: shutil.copyfileobj(f, g)
facts = {"tile_files": n, "tiles_tar_bytes": tar, "tiles_tar_gz_bytes": os.path.getsize(f"{out}/tiles.tar.gz"),
         "area_pbf_bytes": os.path.getsize(f"{out}/area.osm.pbf")}
json.dump(facts, open(f"{out}/graph-facts.json", "w"), indent=1)
print(json.dumps(facts))
PY
cat "$METRICS"
