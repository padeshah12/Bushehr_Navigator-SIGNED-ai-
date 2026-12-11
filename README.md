# Bushehr Navigator

> **Currently under active development — not ready for production use.**

Bushehr Navigator is an Android-first, offline-first navigation project for the **entire Bushehr Province, Iran**—not only Bushehr city. Its goal is to make reliable navigation available across cities, towns, villages, neighborhoods, suburbs, and rural/intercity roads, including areas with weak or no mobile connectivity.

## What we're building

- **Offline maps** for the whole province, designed to work without an active internet connection after the regional data pack is installed.
- **Three map modes:** Street, Satellite, and Hybrid.
- **High-quality satellite imagery**, subject to lawful offline-use and redistribution licensing.
- **Offline car navigation** with route recalculation.
- **Fast bilingual place search** in Persian and English.
- **English voice guidance.**
- A polished Android experience with light and dark themes, smooth interactions, and careful memory, battery, and storage use.

## Intended audience

- People living in Bushehr Province.
- Drivers traveling between cities, towns, and villages.
- Visitors exploring the province.
- Developers and local contributors interested in offline mapping and navigation.

## Planned technology

| Area | Current direction |
| --- | --- |
| Platform | Android |
| Language and UI | Kotlin, Jetpack Compose |
| Map rendering | MapLibre Native |
| Geographic data | OpenStreetMap-derived data |
| Offline map packaging | PMTiles / MBTiles under evaluation |
| Offline search | SQLite FTS5 |
| Car routing | Valhalla / GraphHopper benchmark pending |

These are current engineering directions, not claims that every component is implemented. The routing engine and data packaging format will be selected after real-world tests with Bushehr-region data.

## Development status

**This project is currently under active development.** Requirements and architecture are being established and the Android starter structure is being prepared. Province-wide offline maps, satellite imagery packs, car routing, route recalculation, offline search, and voice guidance are not yet implemented or verified.

There is currently no production APK or release. Interfaces and technical choices may change as prototypes are tested.

## Roadmap

1. Stabilize the Android project and build configuration.
2. Integrate MapLibre and render a real local test map.
3. Build a lawful regional data pipeline for all of Bushehr Province, with a routing buffer beyond the provincial boundary.
4. Validate high-resolution satellite imagery sources, licensing, zoom coverage, and package size.
5. Benchmark and select an offline car-routing engine.
6. Implement bilingual offline search and English voice guidance.
7. Test responsiveness, memory, battery, and storage on representative Android devices.

## Data and licensing

OpenStreetMap data is licensed under the [ODbL](https://www.openstreetmap.org/copyright); attribution and applicable database obligations must be respected. Satellite imagery is separate from OSM and will only be packaged when the provider's terms explicitly allow the intended offline storage and redistribution. The project will not scrape or redistribute proprietary Google Maps tiles.

## Contributing

Early feedback, issue reports, architecture reviews, testing, and documentation contributions are welcome. Please open an issue before beginning a large change. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Disclaimer

This is an independent development project and is not an official product of any government agency, map provider, or imagery provider.
