## Stage 3 tests

| Test | Status | Checked | Failed | Detail |
|---|---|---|---|---|
| S1 highway=track absent in z13 is the profile's rule; z14 children equal profile output | **PASS** | 3 | 0 | profile alone gives 0 z13 transportation features; z14 children: 13/5255/3386 profile={'track': 3} package={'track': 3}; 13/5256/3386 profile={'track': 4} package={'track': 4}; 13/5262/3388 profile={'track': 3} package={'track': 3} |
| S2 named POIs missing from the package: does the profile itself drop them | **PASS** | 370 | 0 | {'poi/named/INTENTIONAL-PROFILE': 370} |
| S3 unnamed POIs: package holds at least what the profile alone emits per (tile, subclass) | **PASS** | 2173 | 0 | source unnamed objects 1417, package features in same cells 2240 |
| S4 objects in z14 tiles that carry no POI/place layer: all explained by the profile | **PASS** | 17 | 0 | Counter({'INTENTIONAL-PROFILE': 17}); n704278522 place=village (unnamed) 14/10485/6761; n4338856812 place=village (unnamed) 14/10484/6758; n4790164426 amenity=bench (unnamed) 14/10534/6872; n7078588344 amenity=weighbridge (unnamed) 14/10558/6868; n7572752587 h |
| S5 named places missing from the package are dropped by the profile itself | **PASS** | 30 | 0 | {'place/named/INTENTIONAL-PROFILE': 21, 'place/unnamed/INTENTIONAL-PROFILE': 9} |
| S4b every unnamed core village/hamlet: the profile itself emits no label for it | **PASS** | 4 | 0 | n704278522 village (50.38361,29.96916): INTENTIONAL-PROFILE (profile emits nothi; n1865200788 village (51.15879,28.90352): INTENTIONAL-PROFILE (profile emits nothi; n4338856812 village (50.36418,30.01241): INTENTIONAL-PROFILE (profile emits nothi; n8575631935  |
| S7 nature reserves / protected areas (closed ways in the core) are in the package park layer, or dropped by the profile itself | **NEEDS REVIEW** | 9 | 0 | in package 7, not in package 2, profile verdicts {'park/named/INTENTIONAL-PROFILE': 1, 'park/named/NOT-TESTED': 1}; park polygons in the package by class: {'nature_reserve': 510, 'conservation': 248, 'wildlife_refuge': 12, 'historic': 1} |
| M1 the 3 missing ways change neither land part, core nor clip | **PASS** | 3 | 0 | added inside land/core/clip/8 km-of-land km2: 0.0/0.0/0.0/0.0; whole added area 1293.118 km2 (open sea) |
| S6 buildings flagged by the centroid test: package polygon equals the profile output | **PASS** | 0 | 0 |  |
| T1 every named city/town/village in the core is in the package | **PASS** | 428 | 0 | core counts by class: {'city': 1, 'town': 41, 'village': 390, 'hamlet': 71}; unnamed ones listed in core-settlements.csv: 4 |
| T2 villages in the core all present in the package | **PASS** | 386 | 0 | core villages=390 (4 unnamed in OSM: each profile-checked by S4b); position tolerance 0.004 deg |
| T2b package place class equals OSM class | **PASS** | 428 | 0 | examples:  |
| T3 every removed old-rectangle place lies outside the Bushehr core | **PASS** | 1555 | 0 | removed city: n26082452 شیراز (Shiraz) in Fars; by province: {'Fars': 1408, 'Kohgiluyeh and Boyer-Ahmad': 80, 'Hormozgan': 21, 'Khuzestan': 46}; in Bushehr province but outside core (sea beyond 5 km?): [] |
| T4 every package z14 tile intersects the clip polygon (a tile cannot be wanted if it does not touch it) | **PASS** | 5559 | 0 | tiles whose CENTRE is outside the polygon (edge tiles): 267, farthest centre 1583 m outside (a z14 tile is about 1.5-2 km wide). The first run of this audit used the centre test and reported FAIL (267 tiles); that criterion was wrong for edge tiles and is repl |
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
| T8 Bushehr-Ganaveh corridor warning (7/10): straight-line samples that lie over water | **PASS** | 10 | 0 | 5 of 10 equally spaced samples are not on land (lon, lat, metres from land): [(50.8143, 28.9991, 1100), (50.7771, 29.0718, 6520), (50.6286, 29.3627, 4028), (50.5915, 29.4354, 4732), (50.5543, 29.5081, 877)]; the report's 3 misses are consistent with this only  |
| T9 core villages with any OSM building mapped within ~1 km (source side of the 23/60 'villages with buildings' figure) | **INFO** | 390 | 0 | 118 of 390 core villages have a mapped building nearby in the source; package-side building completeness is T6/T6b |
| D1 Bushehr: old-vs-new z12 differences are clip-edge effects | **PASS** | 1 | 0 | identical 993, changed geometry 1, lost 0, new-only 0, per layer {'boundary': {'changed_geometry': 1}}; unexplained 0 |
| D1 Borazjan: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 1060, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Ganaveh: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 649, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Deylam: old-vs-new z12 differences are clip-edge effects | **PASS** | 2 | 0 | identical 267, changed geometry 0, lost 2, new-only 0, per layer {'place': {'lost': 2}}; unexplained 0 |
| D1 Kangan: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 984, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Asaluyeh: old-vs-new z12 differences are clip-edge effects | **PASS** | 39 | 0 | identical 748, changed geometry 0, lost 39, new-only 0, per layer {'place': {'lost': 28}, 'landcover': {'lost': 1}, 'landuse': {'lost': 1}, 'transportation': {'lost': 8}, 'transportation_name': {'lost': 1}}; unexplained 0 |
| D1 Jam: old-vs-new z12 differences are clip-edge effects | **PASS** | 5 | 0 | identical 995, changed geometry 0, lost 5, new-only 0, per layer {'place': {'lost': 5}}; unexplained 0 |
| D1 Dayyer: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 539, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Khormoj: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 353, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Ahram: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 452, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Bandar Rig: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 437, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
| D1 Shabankareh: old-vs-new z12 differences are clip-edge effects | **PASS** | 0 | 0 | identical 516, changed geometry 0, lost 0, new-only 0, per layer {}; unexplained 0 |
