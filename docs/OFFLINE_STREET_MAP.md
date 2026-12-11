# Offline Street Map — data pipeline

This is the first data milestone: build a province-wide OpenStreetMap Street vector package. Satellite imagery is out of scope for this phase.

## Pipeline

1. Download the Geofabrik Iran OSM PBF extract.
2. Clip it to a supplied Bushehr Province GeoJSON boundary, retaining a configurable 15 km buffer for roads crossing the provincial edge.
3. Generate vector MBTiles with Planetiler.
4. Convert MBTiles to PMTiles and run PMTiles verification.

The pipeline deliberately does not guess the province boundary. Supply an authoritative, documented boundary and record its provenance and license before a production build.

## Prerequisites

Linux or macOS shell; curl; osmium-tool; Java 17+; Python 3 with Shapely 2 and PyProj 3.6+; PMTiles CLI; Planetiler JAR at tools/planetiler.jar; sufficient disk space for the Iran source, clipped extract, intermediate MBTiles and final PMTiles; and a reviewed Bushehr Province GeoJSON polygon.

Official tools: Planetiler https://github.com/onthegomap/planetiler/releases ; Osmium Tool https://osmcode.org/osmium-tool/ ; PMTiles CLI https://github.com/protomaps/go-pmtiles .

## Build

Run from the repository root:

```bash
bash scripts/download-iran-osm.sh
BUSHEHR_BOUNDARY_GEOJSON=/absolute/path/to/bushehr-province.geojson bash scripts/build-street-map.sh
```

Optional environment variables: DATA_DIR (working directory, default .map-data); BUFFER_METERS (default 15000); PLANETILER_JAR (default tools/planetiler.jar); JAVA_HEAP (default 4g).

Outputs under .map-data/: bushehr-buffered.osm.pbf, bushehr-street.mbtiles, bushehr-street.pmtiles. Raw extracts and generated archives are build artifacts and must not be committed to Git.

## Implementation notes

- The Android preview still uses an online demo style. This pipeline creates data only; it does not yet register PMTiles in the Android app or supply the production Street style JSON.
- Confirm the Planetiler profile and generated tile layers match the eventual MapLibre style.
- Validate coverage across all counties, cities, villages, rural roads, edge connectivity and representative POIs.
- Keep the buffer for future routing graph generation; do not clip routing data exactly at the provincial border.
- OSM data is licensed under ODbL. Preserve attribution to © OpenStreetMap contributors and review obligations for the distribution model: https://www.openstreetmap.org/copyright .
- Check current Geofabrik terms, extract timestamp and checksum for each release: https://download.geofabrik.de/asia/iran.html .

## Acceptance checklist

- [ ] Boundary source, date, license and GeoJSON recorded.
- [ ] Source PBF timestamp and checksum recorded.
- [ ] PMTiles passes pmtiles verify.
- [ ] Cities, villages, counties and connecting roads sampled across the province.
- [ ] Province-edge gaps checked and buffer retained.
- [ ] Street style renders offline in airplane mode.
- [ ] Attribution visible in app and included in distribution notices.
- [ ] Archive size, load time, frame pacing and memory measured on target Android devices.

## Current status

Pipeline scripts and instructions are committed as developer tooling. No province boundary has been supplied or validated, no map archive has been generated, and offline rendering in Android is not yet verified.
