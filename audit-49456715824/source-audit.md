## Source vs package audit

- z13: 37 of 1573 core tiles absent; {'land, nothing in OSM source (legitimately empty)': 34, 'land, OSM source HAS objects (check)': 3}
- z14: 998 of 5964 core tiles absent; {'land, nothing in OSM source (legitimately empty)': 998}
- z14 tiles checked against the source: 2358; source has but tile lacks: {'poi': 52, 'place': 6}
- places in core by class: {'city': 1, 'town': 41, 'state': 1, 'village': 390, 'island': 1, 'hamlet': 71, 'neighbourhood': 83, 'locality': 18, 'square': 3, 'isolated_dwelling': 1, 'quarter': 1}
- city/town/village in core but not in package: 0
- old rectangle places removed (class: reason: count): {'city': {'in ?': 1}, 'town': {'in ?': 65}, 'village': {'in ?': 1489}}
