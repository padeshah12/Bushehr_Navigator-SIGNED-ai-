# OSM place-data import pipeline

This pipeline prepares named settlements, services, amenities, shops, tourism
features and named road features for the SQLite FTS4 index.

## Safety and boundary gate

The Bushehr OSM candidate differs materially from the independent OCHA COD-AB
reference. It is **not approved for production clipping**. Do not run this
pipeline for production until a human GIS reviewer approves the boundary and
updates the documented QA decision. The script requires the explicit
`BOUNDARY_AUDIT_APPROVED=YES` environment gate; this variable is an operator
attestation, not an automated proof of legal correctness.

## Build the dataset

1. Download the Geofabrik Iran PBF with `scripts/download-iran-osm.sh`.
2. Complete and document the provincial boundary review. Do not bypass the gate
   while the candidate remains unapproved.
3. Produce the buffered provincial PBF using the reviewed boundary workflow.
4. Install `osmium-tool` and Python dependencies from `requirements-boundary.txt`.
5. Run:

```bash
BOUNDARY_AUDIT_APPROVED=YES \
  scripts/export-osm-places.sh .map-data/bushehr-buffered.osm.pbf
```

The script uses `osmium tags-filter` to retain named-place, amenity, shop,
tourism, leisure, healthcare, emergency, transit, office, craft and highway
objects. It then exports point, line and polygon geometries as GeoJSON Text
Sequence and converts them to UTF-8 JSONL.

## JSONL schema

Each line is one record compatible with the fields of Kotlin `OfflinePlace`:

- `name`: preferred Persian name, falling back to another available OSM name.
- `category`: OSM-derived category.
- `city`: city/locality tag when present; not guessed spatially.
- `aliases`: available alternative and English names separated by ` | `.
- `latitude`, `longitude`: point coordinates in WGS84.
- `source`, `updatedAt`: provenance and extraction date.

Unnamed objects, invalid geometries and features outside the reviewed province
polygon are skipped. Polygon and line features use an interior representative
point. This is suitable for place-search pins, not for rendering roads or
reconstructing their topology. The importer does not invent city names,
translations, POIs or missing coverage.

## Limitations and next integration step

The output is a build-time data artifact, not yet bundled in the Android app.
The Android index still needs a streaming JSONL importer and a background
installation/update flow. The current `replaceAll(List<OfflinePlace>)` API
materializes the full list and should not be used for a large province dataset
without profiling and memory review.

OSM coverage is uneven. Audit counts by county, settlement and category, inspect
the output, and preserve OSM attribution and ODbL share-alike obligations with
any redistributed database. No generated dataset should be described as
complete until coverage has been measured against authoritative settlement
lists and field checks.
