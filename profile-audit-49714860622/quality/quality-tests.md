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
| T5 roads highway=unclassified found in package | **PASS** | 2893 | 0 | rate 1.0; examples [] |
| T5 roads highway=trunk found in package | **PASS** | 2702 | 0 | rate 1.0; examples [] |
| T5 roads highway=primary found in package | **PASS** | 1424 | 0 | rate 1.0; examples [] |
| T5 roads highway=secondary_link found in package | **PASS** | 1174 | 0 | rate 1.0; examples [] |
| T5 roads highway=track found in package | **PASS** | 1145 | 0 | rate 1.0 (class not required to be complete; shows what the profile keeps); examples [] |
| T5 roads highway=tertiary_link found in package | **PASS** | 872 | 0 | rate 1.0; examples [] |
| T5 roads highway=trunk_link found in package | **PASS** | 793 | 0 | rate 1.0; examples [] |
| T5 roads highway=primary_link found in package | **PASS** | 491 | 0 | rate 1.0; examples [] |
| T5 roads highway=living_street found in package | **PASS** | 266 | 0 | rate 1.0 (class not required to be complete; shows what the profile keeps); examples [] |
| T6 OSM building ways (centroid) found as package building polygons | **PASS** | 6163 | 1 | examples [{'way': 'w509508067', 'lon': 52.33693, 'lat': 27.82138, 'z14': '14/10573/6872'}]; relation multipolygons not checked |
