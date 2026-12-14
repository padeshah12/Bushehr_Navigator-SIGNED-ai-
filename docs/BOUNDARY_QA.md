# Bushehr Province boundary QA

## Why this is a separate gate

Do not treat a basemap outline or a satellite shoreline as the legal administrative boundary. Coastal shorelines move, islands and tidal flats can be represented differently, and satellite imagery does not define province jurisdiction. No boundary should be edited automatically based only on visual mismatch.

## One-command source acquisition

An OSM-derived working boundary is already committed at `data/boundaries/bushehr-osm-admin4.geojson` (see `data/boundaries/README.md`). Install dependencies and fetch the current OCHA reference plus a fresh OSM relation candidate:

```bash
python -m pip install -r requirements-boundary.txt
python scripts/fetch-boundary-sources.py
```

The downloader queries the live HDX CKAN metadata for the current OCHA COD-AB GeoJSON resource, extracts the Bushehr Admin-1 feature, then downloads OSM relation 269575 from Overpass and converts it to GeoJSON. Outputs are written under `data/boundaries/`; they are not auto-committed and must be reviewed with source metadata. If the HDX resource layout changes, inspect the current dataset page and update the downloader rather than substituting an unverified file.

## Candidate datasets to compare

1. **OCHA/HDX Iran COD-AB Admin 1**: 31 province polygons; reviewed for accuracy/completeness on 22 Oct 2024. Dataset metadata and download: https://data.humdata.org/dataset/cod-ab-irn . The source record lists the GeoJSON resource. Check its license/conditions and metadata before redistribution.
2. **OpenStreetMap Bushehr province relation 269575**: https://www.openstreetmap.org/relation/269575 . Useful as an independent geometry candidate but still community-mapped, not a legal cadastral source. OSM province geometry is MultiPolygon; preserve islands/components.
3. **Global Map Iran / National Cartographic Center historical administrative divisions**: https://geo.nyu.edu/catalog/stanford-nw847zp0791 . Historical 2013 dataset based on national mapping authority data; useful as another reference, not presumed current.

## Geometry comparison

Install Python 3.10+, Shapely 2 and PyProj 3.6+:

```bash
python -m pip install "shapely>=2,<3" "pyproj>=3.6"
python scripts/audit-bushehr-boundary.py \
  --candidate data/boundaries/bushehr-province.geojson \
  --reference data/boundaries/ocha-iran-admin1.geojson
```

The script reports geometry validity, polygon-part count, area, extents, symmetric-difference area, Hausdorff distance and intersection-over-union. It does not auto-snap or rewrite coordinates. Inspect all differences before choosing a production geometry.


## Initial automated comparison — 11 Dec 2026

The first GitHub Actions comparison completed successfully using the committed OSM-derived candidate and the downloaded OCHA COD-AB Admin-1 feature (`IRN.003`, Bushehr). Both geometries are valid MultiPolygons, but they differ materially:

| Metric | OSM candidate | OCHA reference |
|---|---:|---:|
| Polygon parts | 5 | 7 |
| Area | 23,763.034 km² | 22,575.327 km² |
| Intersection over union | 0.919158 | — |
| Symmetric difference | 1,951.953 km² (8.0842% of union) | — |
| Hausdorff distance | 10,948.91 m | — |

The OSM candidate area is approximately 5.2611% larger than the OCHA reference. The full machine-readable report and source checksums are in `data/boundaries/audits/2026-12-11-ocha-osm-comparison.json`.

**Decision: NOT APPROVED for production clipping.** A successful comparison workflow means the audit ran, not that the boundary passed acceptance. Inspect the difference polygons, islands, coastal segments and provincial junctions in GIS; explain material discrepancies using authoritative records. Satellite imagery may provide dated visual context but cannot decide administrative jurisdiction. Keep the build script's explicit human-approval gate closed until review is documented.

## Satellite / orthophoto visual QA

Use dated, georeferenced imagery (e.g. Sentinel-2 from Copernicus Data Space) as a visual context layer, not as the legal source of administrative limits. Sentinel-2 offers four bands at 10 m, six at 20 m and three at 60 m; it is useful for coast/island/estuary context but is not cadastral-grade imagery. Sentinel data are available on a free, full and open basis under the Sentinel legal notice; check the exact product and provider terms before packaging imagery into the app. Sources: https://dataspace.copernicus.eu/data-collections/copernicus-sentinel-missions/sentinel-2 and https://cds.climate.copernicus.eu/licences/ec-sentinel. Record acquisition date, cloud cover, pixel size, CRS and license. In QGIS:

1. Load candidate and reference boundaries; reproject the working view to an appropriate local metric CRS (UTM zone 39N for this area).
2. Load a licensed, georeferenced satellite image and set it below the boundary layers.
3. Inspect the entire coast, islands, estuaries, river mouths, salt flats and province junctions at a consistent scale.
4. Distinguish shoreline/waterline changes from administrative boundary disagreements. Flag discrepancies; do not move a legal boundary to follow a recent shoreline.
5. Compare disputed segments with authoritative administrative/cadastral records and document a human-reviewed decision.

## Release gate

- [ ] Source, publisher, version/date, license and download checksum recorded for each boundary.
- [ ] Exactly one Bushehr feature selected from each reference dataset.
- [ ] All geometries valid; MultiPolygon components and islands retained.
- [ ] Quantitative comparison reviewed; every material discrepancy explained.
- [ ] Dated satellite imagery metadata recorded; coastal features visually inspected.
- [ ] No coordinate changes applied without authoritative evidence and review.
- [ ] Approved GeoJSON frozen with checksum and provenance note before map clipping.

**Current status:** the committed OSM-derived candidate and OCHA reference have been downloaded and compared automatically. Both geometries are valid, but the material differences documented above remain unresolved; the candidate is not approved for production. No legal boundary verification or satellite visual review has been completed.


## Boundary source search and rectangle extent — 14 Dec 2026 (no approval)

**Result: no official, downloadable, citable Bushehr boundary was found. The boundary stays unapproved.**

| Source | What it is | Why it is not an approval |
|---|---|---|
| NCC (National Cartographic Center of Iran), via Global Map Iran record `stanford-nw847zp0791` | Polygon shapefile derived from NCC 1:250,000 digital map (1996). Free for non-commercial/academic use; redistribution and commercial use need prior permission. | Not downloadable from the catalog page; 1996 vintage; licence forbids redistribution without NCC permission. No current NCC download was found. |
| UN SALB, Iran | Names the National Geospatial Information Authority as source. | "No datasets currently available". |
| OCHA COD-AB Iran (HDX `cod-ab-irn`) | The only machine-readable candidate with a downloadable file (CC BY 3.0 IGO, `IRN.003`). | The HDX page credits UNHCR as contributor and says the data were accessed from OpenStreetMap, so it may NOT be independent of the OSM candidate (not verified here; to confirm in the dataset's source document). It is a humanitarian reference, not a legal boundary. |
| OSM relation 269575 | Community-mapped, ODbL. | Not an official source. |

Nothing was rebuilt with a "corrected" boundary, because there is no boundary that can be called correct. Nothing was approved; `boundary.status` stays `unapproved-candidate`; no approval variable is set.

### What the current package contains (`scripts/boundary_extent_report.py`, CI run 49273957267, UTM 39N areas)

Package rectangle W,S,E,N = 49.8428, 27.1129, 53.1709, 30.4793, area 121,125 km².

| Measure | km² |
|---|---:|
| OSM candidate (inside rectangle 100%) | 23,763.0 |
| OCHA reference (inside rectangle 100%) | 22,575.3 |
| Agreement (both) | 22,193.2 |
| OSM only | 1,569.8 |
| OCHA only | 382.1 |
| Rectangle outside both (sea, neighbouring provinces, other countries' waters) | ~80% of the rectangle |

Coverage: both candidates are fully inside the rectangle, so no part of Bushehr under either boundary is cut off. Outside Bushehr (OCHA) the rectangle also holds land of Fars (46,433 km²), Kohgiluyeh and Boyer-Ahmad (3,426), Khuzestan (1,904) and Hormozgan (633). The rest is mostly Persian Gulf.

Largest OSM-only areas (lon, lat of a point inside; area): 50.69, 29.91 (616 km², near the Khuzestan/Kohgiluyeh junction); 52.15, 28.28 (368 km², Fars side); 52.65, 27.57 (176 km², near Asaluyeh). Largest OCHA-only areas: 52.75, 27.32 (162 km²); 51.79, 29.06 (85 km²). Whether these are coast, island or junction differences is for the GIS reviewer.

Files: `scripts/boundary_extent_report.py`; the JSON is on branch `ci-boundary-reports`, folder `run-49273957267/`.

### Still needed to approve (human)
1. A GIS reviewer obtains the official province limits from NCC / the Ministry of Interior (or confirms in writing that OCHA or OSM is acceptable) and records name, date, licence and checksum.
2. The reviewer explains the discrepancy areas above.
3. Only then the builder is changed to clip and `boundary.status` is set, with the reviewer's document attached to the PR.


## Decision of 14 Dec 2026: OSM relation 269575 is the operational boundary

The project client decided that OSM relation 269575 is the operational boundary of the map and that no further human approval is awaited.
The earlier sections of this file (comparison with OCHA, the release gate) remain as history. This decision is recorded as what it is:

- `boundary.status = operational-osm` (not `approved`); no approval variable is set; the status is **not** a claim of an official or legal boundary.
- Source: OSM relation 269575 v84 (2026-09-28T12:32:16Z) taken from the same Geofabrik snapshot as the tiles (retrieved 2026-12-14, SHA-256 `2b5fb467…ad4389`), assembled by `scripts/street/osm_boundary.py`.
- Geometry: valid, rings closed, 1 polygon, 42,835.8 km² including the maritime limit. The land part derived from OSM coastline is 22,654.8 km² (IoU 0.992 with OCHA, 0.921 with the older third-party OSM-derived file).
- The package is clipped to land + 5 km of sea + 3 km margin (`boundary-clip.poly`); see `docs/OFFLINE_STREET_PACKAGE.md` for the layers, tile-level check and ODbL notes.
- The ODbL review is still open (`redistributionReviewed = false`).
- Evidence: CI runs 49403189948 (boundary layers, 33 s) and 49403189788 (package, tests, emulator); files in release `street-49403189788` and branch `ci-boundary-reports`.
