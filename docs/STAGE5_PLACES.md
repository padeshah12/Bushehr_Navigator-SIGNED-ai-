# Places: offline search, saved places, Explore (stage C/D/E, 17-18 Dec 2026)

Final tested commit: `49390ab` (code). CI: street package + APK + emulator [50147722270](https://github.com/padeshah12/Bushehr_Navigator-SIGNED-ai-/actions/runs/50147722270) SUCCESS, 96 of 96 checks; Android build and unit tests [50147734737](https://github.com/padeshah12/Bushehr_Navigator-SIGNED-ai-/actions/runs/50147734737) SUCCESS. APK: pre-release `street-50147722270`. Times and the failed/superseded runs: `EVIDENCE_STAGE5.md`.

**Real phone: NOT TESTED** (no phone in this session; target Redmi Note 14 Pro 4G). Everything below ran on the CI emulator. No `BOUNDARY_AUDIT_APPROVED`; boundary stays "operational-osm"; ODbL review open; `redistributionReviewed=false`.

## What was built
- `scripts/street/build_places.sh` takes the same Geofabrik snapshot as the tiles (sha256 compared with `boundary-meta.json`, mismatch fails), cuts it with the clip polygon, exports named objects and keeps those inside `boundary-core.geojson` (the operational boundary). It never reads `BOUNDARY_AUDIT_APPROVED`; the old gated script `export-osm-places.sh` is untouched.
- Every record keeps its OSM id (`n/w/r`; osmium area ids are converted back to the way/relation they come from) and the tag its name came from. Settlements need a real `name`, `name:fa`, `name:en` or `official_name` tag; brand/operator never name a village.
- `verify_places.py` re-reads every settlement by id from the source extract (`osmium getid`) and requires the name and `place` class to match. Final run: 562 settlements, 562 verified, PASS.
- The result is the package layer `places.jsonl` (14,441 records, 3.4 MB, sha256 in the manifest, checked by the app's package validator). The app builds its SQLite FTS index from it once per package version; the index key is package id, version and file hash.
- Search: Persian/Arabic normalisation, prefix match, ranking (exact name, then city/town/village, roads last). A result opens on the map with a marker and a place card (zoom 15). Saved places store coordinates (survive restart, open on the map). Explore: Persian categories mapped to OSM tags, each with the real count, rows with 0 show "بدون داده".

## Data (from the final package, `places-report.md`)
- 14,441 records: roads 9,011 (one per name and ~2 km cell), villages 444, hamlets 66, towns 48, cities 4, plus shops, offices, worship, schools, parks, banks, restaurants, fuel, pharmacies (38), hospitals (55), hotels (50) and more.
- Reconciled with stage 3: village nodes 386 (= 390 villages minus 4 unnamed), town nodes 41, city node 1. The other village records are named village polygons/relations.
- Named well-known places found with OSM ids: بوشهر, برازجان, عسلویه, کنگان, خورموج, گناوه, دیر, جم, دیلم, خارک, بندر ریگ, شبانکاره, اهرم. "تنگستان" is not a settlement in the data (county), so it is not found as one.
- 100 named objects have no usable category (named junctions, gates that are part of filtered ways); they are kept as "مکان".

## Tests (emulator, Airplane Mode)
| Test | Result |
|---|---|
| Search بوشهر، برازجان، عسلویه، کنگان، گناوه، خارک، خورموج، داروخانه، بیمارستان and "Bushehr" returns real results offline | PASS (10 of 10) |
| Tap a result: opens on the map with a place card | PASS |
| Save from the card, restart the app, place is in Saved, opens on the map again | PASS |
| Explore shows Persian categories with real counts; category lists real places | PASS |
| Unit tests: parsing, saved-place codec, ranking, category labels, converter (area ids, brand-only villages) | PASS |
| Provenance check of settlements against the source extract | PASS 562/562 |
| Tiles unchanged | `tiles.pmtiles` sha256 `c3ba0862...cf9d9a` as in stages 1-4 |

## Defects found by this stage and fixed
1. The provenance check FAILED in run 50133707576 (1,273 area ids unusable) but the CI step stayed green because `tee` hid the exit code. Fixed with `pipefail`; area ids converted. (CI defect, would have let a failed check pass.)
2. A search replaced by a newer one showed "The coroutine scope left the composition" as an error (run 50140283354). Cancellation is now not treated as an error; fixed and re-tested.
3. Raw English tags (`aeroway`, `office`) appeared as categories; the free-text `is_in` ("bushehr province iran") showed as a city. Fixed.
4. My first Explore test did not scroll to the pharmacy row (test defect). Fixed.
5. A superseded run (50133707576 while a newer commit was pushed) now released correctly, which supports the tag-first release fix (R14); the exact cause is still a hypothesis.

## Not done / open
- Real phone: first-start import time of 14k records, search latency, Persian keyboard typing, legibility on the real screen. The emulator test passes the Persian query through a debug-only intent because adb cannot type Persian.
- No fuzzy or typo-tolerant search; no address search (OSM has few addresses); no distance ranking; results are limited to 30/100.
- Data is only as good as OSM (names, completeness). Villages are not invented or added.
- The place index is an ODbL derivative; attribution on search results is "OpenStreetMap contributors" in the package/map; share-alike and redistribution questions belong to the open ODbL review.
- Explore chips on the map screen still open Explore generally.
