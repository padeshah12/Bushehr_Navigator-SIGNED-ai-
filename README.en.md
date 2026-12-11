# Bushehr Navigator

> **Currently under active development — not ready for production use.**

Bushehr Navigator is an Android-first, offline-first navigation project for the entire Bushehr Province, Iran—not only Bushehr city. It aims to cover cities, towns, villages, neighborhoods, suburbs, and rural/intercity roads.

## Planned features
- 🗺️ Offline regional maps with Street, Satellite, and Hybrid modes.
- 🛰️ High-quality satellite imagery, subject to lawful offline-use and redistribution licensing.
- 🚗 Offline car routing with route recalculation.
- 🔎 Fast Persian and English offline place search.
- 🔊 English voice guidance.
- 🌞 Light and 🌙 dark themes, with system-theme support.
- ⚡ A smooth, visual-first interface with attention to memory, battery, and storage.

## Intended technology
| Area | Current direction |
|---|---|
| Platform | Android |
| Language / UI | Kotlin, Jetpack Compose |
| Map rendering | MapLibre Native |
| Geographic data | OpenStreetMap-derived data |
| Offline packaging | PMTiles / MBTiles under evaluation |
| Search | SQLite FTS5 |
| Car routing | Valhalla / GraphHopper benchmark pending |

These are engineering directions, not claims that all components are implemented.

## Development status
This project is under active development. The repository currently contains project documentation and initial planning. Province-wide offline map data, satellite imagery, routing, search, and voice guidance are not yet implemented or verified. No production APK is currently provided.

## Roadmap
- [ ] Stabilize Android project and build configuration.
- [ ] Integrate MapLibre and render a local test map.
- [ ] Build the offline data pipeline for all of Bushehr Province.
- [ ] Validate licensed high-resolution satellite imagery.
- [ ] Benchmark and select an offline car-routing engine.
- [ ] Implement bilingual offline search and English voice guidance.
- [ ] Test responsiveness, memory, battery, and storage on real devices.

## Data and licensing
OpenStreetMap data is licensed under the [ODbL](https://www.openstreetmap.org/copyright). Satellite imagery is separate from OSM and will only be used where offline storage and redistribution are permitted.

## Contributing
Feedback, issue reports, testing, and documentation contributions are welcome. Please open an issue before beginning a large change. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Disclaimer
This is an independent development project and is not an official product of any government agency, map provider, or imagery provider.

[نسخهٔ فارسی](README.md)
