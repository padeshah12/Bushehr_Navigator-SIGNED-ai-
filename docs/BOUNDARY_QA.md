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
