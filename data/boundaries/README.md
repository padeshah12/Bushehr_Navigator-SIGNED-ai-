# Bushehr boundary data

## Included dataset

- File: `bushehr-osm-admin4.geojson`
- Feature: Bushehr Province, ISO 3166-2 `IR-06`
- Geometry: `MultiPolygon` (5 polygon parts)
- CRS: WGS 84 longitude/latitude (EPSG:4326)
- Source snapshot: `ssepehrnoush/Iran-geojson-map-boundaries`, file `ir_states_boundaries_coordinates.geojson`, branch `master`
- Upstream file URL: https://github.com/ssepehrnoush/Iran-geojson-map-boundaries/blob/master/ir_states_boundaries_coordinates.geojson
- Upstream project documents the data as derived from OpenStreetMap via Mapzen.
- Data licence: Open Database License 1.0 (ODbL); attribution required: **© OpenStreetMap contributors**. Keep this notice with redistributed data and comply with ODbL share-alike for a derivative database.
- OSM copyright: https://www.openstreetmap.org/copyright
- ODbL text: https://opendatacommons.org/licenses/odbl/1-0/

## Validation performed on import

- Parsed as a GeoJSON FeatureCollection.
- Selected the unique feature tagged `ISO3166-2=IR-06`.
- Confirmed MultiPolygon geometry with 5 parts.
- Checked every linear ring is closed and coordinates fall within plausible geographic ranges.

## Important limitations

This is an **OSM-derived working boundary**, not a certified or legally authoritative provincial boundary. These structural checks do not establish positional accuracy, topology validity, agreement with OCHA/COD-AB, or agreement with satellite imagery. No satellite image was downloaded or visually compared during import. Do not silently snap, shift, or replace this geometry based on coastline imagery. The separate boundary QA workflow must compare it against an independent reference and document discrepancies before production approval.

## Independent comparison status — 11 Dec 2026

The OSM-derived candidate was compared in GitHub Actions with the OCHA COD-AB Admin-1 Bushehr feature (`IRN.003`). Both geometries are valid MultiPolygons, but the measured symmetric difference is 1,951.953 km² (8.0842% of union), IoU is 0.919158, and Hausdorff distance is 10,948.91 m. The OSM candidate is about 5.2611% larger in area.

See `audits/2026-12-11-ocha-osm-comparison.json` and `../../docs/BOUNDARY_QA.md`. **The candidate is not approved for production clipping.** A valid geometry and successful automated workflow do not establish legal correctness. Human GIS review of islands, coastline and disputed edges remains required.


## Update 14 Dec 2026

The operational boundary of the street package is now taken directly from OSM relation 269575 in the Geofabrik snapshot used for the tiles
(`scripts/street/osm_boundary.py`), not from the third-party file above. The file above is used only as an informational comparison.
It is an operational, OSM-based boundary, not an official or legal one. See `docs/OFFLINE_STREET_PACKAGE.md`.
