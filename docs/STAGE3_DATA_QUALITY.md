# Stage 3: map data quality audit (16 Dec 2026)

Package audited: release `street-49403189788` (commit `62b8b2a`). Source: Geofabrik snapshot sha256 `2b5fb467…ad4389`, identity verified in every audit run.
Profile: Planetiler **v0.11.2** (commit `2c7abb8`), OpenMapTiles profile submodule `af9ee96`; its layer sources are stored in release `profile-audit-49715688846` (`profile-audit-src.tgz`) and branch `ci-boundary-reports/profile-audit-49715688846/`.
Final audit run: 49715688846, commit `47d37b8`, 2026-12-16 04:07:50Z to 04:11:06Z (Tehran 07:37:50 to 07:41:06, Jalali 1405/09/25, 3 m 16 s). All evidence: `docs/EVIDENCE_STAGE3.md`, raw outputs `docs/audit-stage3/`.
Method: the same Planetiler jar is run on a mini PBF holding only the objects that are absent from the package; what it emits is the profile's own decision, independent of my reading of the code.
Everything is reproducible with workflow `profile-audit.yml` (scripts `profile_audit.py`, `data_quality_audit.py`, `stage3_summary.py`).

## Result: 25 PASS, 1 NEEDS REVIEW, 0 FAIL (final run). No defect in the package was found.

### 1. highway=track in three z13 tiles — PASS
`Transportation.java` sets `entry(CLASS_TRACK, 14)` and `routeRank == 1 ? 12 : …` for tracks (minzoom 14 unless a rank-1 route), so tracks exist only from z14. Profile run alone: 0 z13 transportation features in the three tiles; z14 children: 3, 4, 3 tracks. Package z14 children: 3, 4, 3 tracks (identical). The z13 emptiness is deliberate; effect: tracks are first drawn at z14 (and z15+ overzoom), none lost.

### 2. POI "52 mismatches" — PASS (all explained, 0 unexpected)
- The old count of 52 was tiles crossed by area POIs (a way was sampled along its outline, so a single reserve polygon marked many tiles; 41 were `leisure=nature_reserve`). At object level, only **11 POI objects** lie in z14 tiles that carry no POI layer (list in `tile-level-mismatch-objects.csv`): 3 `emergency=ambulance_station` (n8440138554, w757436705, w1156857377), 1 `leisure=nature_reserve` (w438530042), `historic=tomb` n7572752587, `leisure=horse_riding` n8789859899, `craft=sawmill` n11434286514, `amenity=car_wash` n13521574499, `healthcare=rehabilitation` w751605255, unnamed `amenity=bench` n4790164426 and `amenity=weighbridge` n7078588344. For each, the profile alone emits nothing: **INTENTIONAL-PROFILE**.
- Nature reserves are handled by `Park.java` (`nature_reserve`, `protected_area`) into the park layer, not POI. (Park features in the package were not re-checked here.)
- Whole core: 370 named POIs absent from the package are all absent from the profile output too (0 unexpected). 3,079 named POIs are in the package. Unnamed POIs: 1,417 source objects; profile alone emits 2,173 unnamed features in those tiles, package holds 2,240 (0 cells with fewer).
- Why ambulance stations are dropped: the class/subclass list comes from the OpenMapTiles mapping used at build time, not from `Poi.java`; the empirical profile run is the evidence, the mapping file itself was not read.
- Not exactly reconciled: the original 52 tile ids were not stored, so I cannot map each of the 52 tiles to objects one by one. The object-level list above supersedes it.

### 3. Place "6 mismatches" — PASS
Six place objects in layerless tiles, each profile-dropped: unnamed `place=village` n704278522 (50.38361, 29.96916) and n4338856812 (50.36418, 30.01241); unnamed `place=hamlet` n13068198034, n13068198116, n13068198288; `place=square` n10758109060 (سراهی شیف). Intentional (profile rules), not extraction faults. Whole core: 21 named places absent from the package are all profile-dropped; hamlets and `locality`/`square` classes are not emitted.

### 4. Settlements — PASS with one NEEDS REVIEW
- Removed city: **Shiraz** (n26082452, 52.5378 E 29.60602 N, Fars). Old rectangle removed 1,555 city/town/village nodes in total (Fars 1,408, Kohgiluyeh and Boyer-Ahmad 80, Khuzestan 46, Hormozgan 21); none lies in Bushehr. List with ids: `removed-places.csv`.
- Core: 1 city, 41 towns, 390 villages, 71 hamlets (OSM). All 428 named city/town/village nodes are in the package with the same class (T1, T2b PASS).
- T2 NEEDS REVIEW: 4 of the 390 villages are unnamed in OSM (n704278522, n1865200788, n4338856812, n8575631935) and carry no label. Two (n704278522, n4338856812) are proven profile-dropped (above); the other two were not individually run through the profile.

### 5. Geographic quality — PASS
- Neighbouring provinces: every package z14 tile intersects the clip polygon (5,559/5,559); tile centres by province: Bushehr 3,937, sea 1,248, Fars 293, Khuzestan 46, Hormozgan 16, Kohgiluyeh and Boyer-Ahmad 19; none farther than 5 km from the core. 267 edge tiles have their centre outside the polygon (up to 1,583 m): normal for edge tiles.
- Roads: 76,000+ sample points every ~300 m along OSM highways in the core; 100 % found within 40 m in every class (residential 48,833, service 8,394, tertiary 6,068, secondary 4,068, unclassified 2,893, trunk 2,702, primary 1,424, links, track 1,145, living_street 266).
- Buildings: 6,163 of 6,163 building ways have a package polygon at their representative point (relations not checked).
- Suspicious items: none left. The one flagged building (w509508067, 52.33693 E 27.82138 N) was a test artefact: a concave outline whose vertex-mean centroid lies 39.5 m outside it; the package polygon has the same area (8,087.6 m2) as the profile output. The test now uses a representative point.

## Honest log of audit-tool defects (kept, not hidden)
- First data-quality run (49712632204): T4 FAIL (267 tiles) because the criterion used tile centres; wrong for edge tiles, replaced by tile/polygon intersection (PASS). First profile verdicts also showed 1,415 "UNEXPECTED" unnamed POIs, an artefact of matching unnamed objects to any nearby feature; replaced by per-(tile, subclass) counts. Both first outputs remain on branch `ci-boundary-reports/profile-audit-49712632204/`.
- Earlier tool crashes (TagList, sort of None, misplaced helper, clone path) failed runs 49711087532, 49711478723, 49712030217, 49713479676; no results were taken from them.
- The evidence branches were previously overwritten on each run; this is fixed (additive) from this stage. Earlier runs on those branches before the fix (audit-49456715824, polygon runs) survive only as pre-release assets where they were published.

## Remaining
- Reconcile the 52 original tile ids (optional), run the 2 other unnamed villages through the profile, check park-layer presence for the nature reserves.
- No structural change to the profile or package was needed; none was made. ODbL review and a real phone test remain open from the previous order.
