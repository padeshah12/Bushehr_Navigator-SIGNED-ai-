## Data-quality tests

| Test | Status | Checked | Failed | Detail |
|---|---|---|---|---|
| T1 every named city/town/village in the core is in the package | **PASS** | 428 | 0 | core counts by class: {'city': 1, 'town': 41, 'village': 390, 'hamlet': 71}; unnamed ones listed in core-settlements.csv: 4 |
| T2 villages in the core all present in the package | **NEEDS REVIEW** | 390 | 4 | core villages=390 (390 earlier); position tolerance 0.004 deg; absent rows in core-settlements.csv |
| T2b package place class equals OSM class | **PASS** | 428 | 0 | examples:  |
| T3 every removed old-rectangle place lies outside the Bushehr core | **PASS** | 1555 | 0 | removed city: n26082452 شیراز (Shiraz) in Fars; by province: {'Fars': 1408, 'Kohgiluyeh and Boyer-Ahmad': 80, 'Hormozgan': 21, 'Khuzestan': 46}; in Bushehr province but outside core (sea beyond 5 km?): [] |
| T4 every package z14 tile intersects the clip polygon (a tile cannot be wanted if it does not touch it) | **PASS** | 5559 | 0 | tiles whose CENTRE is outside the polygon (edge tiles): 267, farthest centre 1583 m outside (a z14 tile is about 1.5-2 km wide). The first run of this audit used the centre test and reported FAIL (267 tiles); that criterion was wrong for edge tiles and is replaced by this one, both results are kept  |
| T4b tiles in neighbouring provinces stay within margin (3 km + 2 km tile slack) of the core | **PASS** | 5559 | 0 | far tiles: [] |
| T5 roads highway=residential found in package | **PASS** | 48833 | 0 | rate 1.0; examples [] |
| T5 roads highway=service found in package | **PASS** | 8394 | 0 | rate 1.0 (class not required to be complete; shows what the profile keeps); examples [] |
| T5 roads highway=tertiary found in package | **PASS** | 6068 | 0 | rate 1.0; examples [] |
| T5 roads highway=secondary found in package | **PASS** | 4068 | 0 | rate 1.0; examples [] |
| T5i roads highway=footway (informational: what the profile keeps) | **INFO** | 3278 | 0 | rate 1.0; no pass/fail rule for this class |
| T5 roads highway=unclassified found in package | **PASS** | 2893 | 0 | rate 1.0; examples [] |
| T5 roads highway=trunk found in package | **PASS** | 2702 | 0 | rate 1.0; examples [] |
| T5 roads highway=primary found in package | **PASS** | 1424 | 0 | rate 1.0; examples [] |
| T5 roads highway=secondary_link found in package | **PASS** | 1174 | 0 | rate 1.0; examples [] |
| T5 roads highway=track found in package | **PASS** | 1145 | 0 | rate 1.0 (class not required to be complete; shows what the profile keeps); examples [] |
| T5 roads highway=tertiary_link found in package | **PASS** | 872 | 0 | rate 1.0; examples [] |
| T5 roads highway=trunk_link found in package | **PASS** | 793 | 0 | rate 1.0; examples [] |
| T5i roads highway=pedestrian (informational: what the profile keeps) | **INFO** | 501 | 2 | rate 0.996; no pass/fail rule for this class |
| T5 roads highway=primary_link found in package | **PASS** | 491 | 0 | rate 1.0; examples [] |
| T5 roads highway=living_street found in package | **PASS** | 266 | 0 | rate 1.0 (class not required to be complete; shows what the profile keeps); examples [] |
| T5i roads highway=path (informational: what the profile keeps) | **INFO** | 222 | 0 | rate 1.0; no pass/fail rule for this class |
| T5i roads highway=steps (informational: what the profile keeps) | **INFO** | 114 | 0 | rate 1.0; no pass/fail rule for this class |
| T5i roads highway=cycleway (informational: what the profile keeps) | **INFO** | 14 | 0 | rate 1.0; no pass/fail rule for this class |
| T5i roads highway=bridleway (informational: what the profile keeps) | **INFO** | 4 | 0 | rate 1.0; no pass/fail rule for this class |
| T6 OSM building ways (centroid) found as package building polygons | **PASS** | 6163 | 0 | examples []; relation multipolygons not checked |
| T6b OSM multipolygon building relations (representative point) found as package polygons | **PASS** | 259 | 0 | examples [] |
| T7 old-vs-new z12 differences occur only where the 3x3 window leaves the clip polygon | **NEEDS REVIEW** | 12 | 3 | [{'area': 'Deylam', 'z12_old': 233, 'z12_new': 231, 'window_outside_clip_fraction': 0.183}, {'area': 'Asaluyeh', 'z12_old': 708, 'z12_new': 670, 'window_outside_clip_fraction': 0.124}, {'area': 'Jam', 'z12_old': 931, 'z12_new': 926, 'window_outside_clip_fraction': 0.002}]; unexplained: ['Bushehr (wi |
| T8 Bushehr-Ganaveh corridor warning (7/10): straight-line samples that lie over water | **PASS** | 10 | 0 | 5 of 10 equally spaced samples are not on land (lon, lat, metres from land): [(50.8143, 28.9991, 1100), (50.7771, 29.0718, 6520), (50.6286, 29.3627, 4028), (50.5915, 29.4354, 4732), (50.5543, 29.5081, 877)]; the report's 3 misses are consistent with this only if they are these samples; old and new p |
| T9 core villages with any OSM building mapped within ~1 km (source side of the 23/60 'villages with buildings' figure) | **INFO** | 390 | 0 | 118 of 390 core villages have a mapped building nearby in the source; package-side building completeness is T6/T6b |
