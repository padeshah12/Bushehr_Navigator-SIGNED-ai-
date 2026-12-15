# Source-vs-package data audit (client order of 15 Dec 2026)

Reproducible: workflow `package-audit.yml` (run 49458186682, commit `5b53b32`), scripts `scripts/street/source_tile_audit.py`, `scripts/street/missing_ways_impact.py`.
Audited package: release `street-49403189788` (commit `62b8b2a`). Source: the Geofabrik snapshot with sha256 `2b5fb467…ad4389`,
restored from the cache saved by boundary run 49403189948; the workflow **fails** if that sha256 differs from the one recorded in the package's `boundary-meta.json` (it passed), and it re-derives the boundary layers and asserts their hashes equal the release's.
Raw outputs: `docs/audit-2026-12-15/` (json, md, per-tile CSV with 1,035 rows, missing-ways.json) and branch `ci-boundary-reports/audit-49458186682/`.

## A. Absent core tiles (a missing tile is neither success nor failure by itself)

Method: every z13/z14 tile intersecting the core polygon but absent from the PMTiles directory is classified by land fraction (land part polygon) and by what the OSM source (clip extract) holds inside it.

| Zoom | core tiles | absent | land, source has nothing | land, source has objects | sea only | coast |
|---|---|---|---|---|---|---|
| z13 | 1,573 | 37 | 34 | 3 | 0 | 0 |
| z14 | 5,964 | 998 | 998 | 0 | 0 | 0 |

- All 1,035 absent tiles are 100 % land; none is sea or coast, so no water area renders wrongly as land colour.
- The 3 z13 tiles with source objects (5255/3386, 5256/3386, 5262/3388 around 50.95–51.26 E, 29.67–29.75 N) hold only `highway=track` (7, 7, 5 segments). Their z14 children are present (3/4, 4/4, 3/4). Tracks are drawn from z14 in the style/profile, so the z13 tile is legitimately empty; no feature is lost. (Statement rests on the source tags and the children being present; the OMT minzoom for tracks was not re-verified in the profile code.)

## B. Present z14 tiles vs source (2,358 tiles with source objects checked)

| Layer | tiles where source has objects | tile carries layer | mismatches |
|---|---|---|---|
| roads | 2,303 | 2,303 | 0 |
| buildings | 316 | 316 | 0 |
| POI | 518 | 466 | 52 |
| place | 465 | 459 | 6 |

Source objects behind the mismatches: POI — `leisure=nature_reserve` (41), `emergency=ambulance_station` (3), car wash, rehabilitation, horse riding, park, bench (unnamed), tomb, sawmill, weighbridge (unnamed), one each; place — 3 unnamed hamlets, 2 unnamed villages, 1 `place=square`.
Reading: these are classes or unnamed objects that the OpenMapTiles-style profile does not emit as POI/place (unnamed places have no label; nature reserves belong to a park layer). This is consistent with the data but I did not diff against the profile source, so it is recorded as "explained by tags, profile not diffed". Roads and buildings: complete.

## C. Places and the removed old-rectangle items

- OSM places inside the core: 1 city, 41 towns, 390 villages, 71 hamlets, 83 neighbourhoods, others. City/town/village in core but not in the package: **0** (exact (name, class) match over all z14 tiles).
- The old rectangle (`49.8428,27.1129,53.1709,30.4793`) held in the source: 2 cities, 106 towns, 1,879 villages. Removed because they lie outside the Bushehr boundary:

| Class | removed | where (OCHA Admin-1) |
|---|---|---|
| city | 1 | Fars |
| town | 65 | Fars 58, Kohgiluyeh and Boyer-Ahmad 3, Hormozgan 2, Khuzestan 2 |
| village | 1,489 | Fars 1,349, Kohgiluyeh and Boyer-Ahmad 77, Khuzestan 44, Hormozgan 19 |

- So "cities 2→1" = the Fars city removed (the city kept is the one inside Bushehr). City names were not extracted in this run.
- "villages 1409→352" are the z10-tile counts of the two packages (different measure from 1,879 → 390 in the source). 390 villages lie in the core; all are present in the package; 352 is the number drawn at z10 (rank filter), not a loss.
- Nothing in Bushehr's land or core was removed.

## D. The 3 ways of relation 269575 missing from the Geofabrik extract

Fetched in CI from the OSM API (way/full): 305917633 (57.7 km), 305917632 (38.0 km), 305917647 (37.7 km); all untagged-for-land maritime territorial limits (`admin_level=2`, `maritime=yes`, "12 nm from island coastline" / "median line between two islands").
Area of the relation without them 42,835.8 km², with them 44,128.9 km² (+1,293.1 km², all open sea). Added inside land part: 0.0 km²; inside core: 0.0 km². Gap without them 0.0 km. Effect on package geometry and coverage: **none** (all in sea beyond the 5 km kept).

## Limits
Audit samples way geometry every ≤0.002° for tile membership; a tile touched only by a sub-sample gap could be mis-flagged. Places are matched by name and class. Nothing here is a legal or official-boundary statement.
