## Source vs package audit

- z13: 37 of 1573 core tiles absent; {'land, nothing in OSM source (legitimately empty)': 34, 'land, OSM source HAS objects (check)': 3}
- z14: 998 of 5964 core tiles absent; {'land, nothing in OSM source (legitimately empty)': 998}
- ABSENT tile with source objects: z13/5255/3386 (50.95459,29.7453) road: highway=track x7; z14 children present 3/4
- ABSENT tile with source objects: z13/5256/3386 (50.99854,29.7453) road: highway=track x7; z14 children present 4/4
- ABSENT tile with source objects: z13/5262/3388 (51.26221,29.66896) road: highway=track x5; z14 children present 3/4
- mismatch source objects: {'poi': {'leisure=nature_reserve|named': 41, 'emergency=ambulance_station|named': 3, 'amenity=car_wash|named': 1, 'healthcare=rehabilitation|named': 1, 'leisure=horse_riding|named': 1, 'leisure=park|named': 1, 'amenity=bench|unnamed': 1, 'historic=tomb|named': 1, 'craft=sawmill|named': 1, 'amenity=weighbridge|unnamed': 1}, 'place': {'place=hamlet|unnamed': 3, 'place=village|unnamed': 2, 'place=square|named': 1}}
- z14 tiles checked against the source: 2358; source has but tile lacks: {'poi': 52, 'place': 6}
- places in core by class: {'city': 1, 'town': 41, 'state': 1, 'village': 390, 'island': 1, 'hamlet': 71, 'neighbourhood': 83, 'locality': 18, 'square': 3, 'isolated_dwelling': 1, 'quarter': 1}
- city/town/village in core but not in package: 0
- old rectangle places removed (class: reason: count): {'city': {'in Fars': 1}, 'town': {'in Fars': 58, 'in Kohgiluyeh and Boyer-Ahmad': 3, 'in Hormozgan': 2, 'in Khuzestan': 2}, 'village': {'in Fars': 1349, 'in Hormozgan': 19, 'in Khuzestan': 44, 'in Kohgiluyeh and Boyer-Ahmad': 77}}
