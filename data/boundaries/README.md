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
