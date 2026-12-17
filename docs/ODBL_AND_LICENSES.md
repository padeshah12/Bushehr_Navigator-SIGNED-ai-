# ODbL and redistribution status of the OSM street package

**Status: no legal review has been done. No legal approval is claimed. The package is NOT ready for public release.**
This file records facts and open questions. It is not legal advice and draws no legal conclusion.

## 1. What `redistributionReviewed=false` means

`manifest.json -> license.redistributionReviewed` is written by `scripts/street/assemble_package.py`, always `false`.
Nothing in the build can set it to `true`; it may only be changed by a human after a recorded licence review.

App behaviour (`MapPackageModels.kt`, readiness):

| Situation | Readiness | Production install | Debug (DEVELOPMENT) install |
|---|---|---|---|
| boundary `operational-osm` + `redistributionReviewed=false` | `LICENSE_UNREVIEWED` | refused | allowed |
| boundary unapproved candidate | `BOUNDARY_UNAPPROVED` | refused | allowed |
| `redistributionReviewed=true` and boundary acceptable | `READY` | allowed | allowed |

The flag therefore blocks any production installation. Setting it to `true` without a review is forbidden by project rules.
The boundary status `operational-osm` is a client decision (14 Dec 2026), not an official or legal boundary.

## 2. Obligations found (sources: opendatacommons.org ODbL 1.0 text, OSMF Attribution Guidelines, OpenMapTiles docs)

| # | Requirement | Where it is met today | Open |
|---|---|---|---|
| 1 | Attribution naming OpenStreetMap and indicating ODbL; "© OpenStreetMap contributors" is accepted | In-app attribution chip on the map; manifest `attribution`; map style attribution `© OpenStreetMap contributors · © OpenMapTiles` | none known, to be confirmed by reviewer |
| 2 | Licence information reachable by the user (link to openstreetmap.org/copyright) | Offline maps panel licence line ends with `openstreetmap.org/copyright`; manifest `license.dataLicense = ODbL-1.0` | the full ODbL text is not shipped inside the package or the app |
| 3 | Produced Work notice when used publicly (ODbL 4.3) | covered by items 1-2 | whether the rendered map counts as a Produced Work is for the reviewer |
| 4 | Derivative Database: share-alike (4.4) | not decided | **Is the PMTiles a Derivative Database or a Produced Work?** A clipped extract of OSM data is likely to be treated as a derivative database; not decided here |
| 5 | Access to a machine-readable copy or a file of alterations plus method (4.6) | Build scripts, workflows, boundary files and reports are in the repository and in GitHub Releases (private repo) | publication channel for a public release is undefined |
| 6 | "© OpenMapTiles" for OpenMapTiles-schema output | included in the attribution string | whether it applies to Planetiler output of the schema is unconfirmed |
| 7 | Other components: Vazirmatn font (OFL), MapLibre Native (BSD-2), Planetiler (Apache-2.0), OpenMapTiles schema, Planetiler auxiliary sources (water polygons, Natural Earth) | glyph step noted as OFL in the workflow | notices/licence files are not bundled in the package; auxiliary-source licences not reviewed |

## 3. Facts about the data

- Source: Geofabrik Iran extract (OSM data, ODbL), snapshot sha256 recorded in `boundary-meta.json` / package provenance.
- Boundary: OSM relation 269575 (v84), also ODbL data.
- The package is a clipped subset of that data, converted to vector tiles (altered form).

## 4. What must happen before any public release (not done)

1. A qualified legal review classifies the package (Derivative Database vs Produced Work) and records the result in the repository.
2. Ship licence texts/notices (ODbL link and text, OFL, MapLibre, OpenMapTiles) in the package or app About screen.
3. Define the channel offering the source/alterations (item 5).
4. Only then may a human set `redistributionReviewed=true`, with the review reference in the manifest.

Until then: debug/development use only; no claim of legal approval or release readiness.
