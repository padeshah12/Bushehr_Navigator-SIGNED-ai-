# Technical Architecture

## Application
- Android, Kotlin, Jetpack Compose.
- Separate presentation, domain, and data responsibilities.
- Explicit loading, error, and offline states.
- Light, dark, and system theme support.

## Map rendering — selected engine
MapLibre Native Android is the selected map renderer. The Android SDK is pinned to **13.5.5** in the app module. It renders vector and raster map sources; it is not itself a routing engine, map-data provider, or satellite-imagery license.

The app currently embeds a MapLibre MapView in the Compose home screen and centers the preview on Bushehr Province. The preview style currently uses the public MapLibre demo style and therefore requires internet access. It is for integration testing only and is **not** the production/offline map source.

Planned styles:
- **Street:** locally packaged vector roads, labels, buildings, and points of interest.
- **Satellite:** licensed offline raster imagery.
- **Hybrid:** satellite imagery with local road and label overlays.

## Offline data packaging
PMTiles and MBTiles are the current packaging candidates. MapLibre Android can read PMTiles sources from local device files, but PMTiles sources do not provide offline pack downloads or caching. The app must manage package import/download, integrity checks, versioning, storage, and local source registration itself. Renderer support for a tile format is not a complete offline package-management system.

## Geographic data pipeline
1. Obtain appropriately licensed OSM extracts for the whole province plus a routing buffer.
2. Validate geographic coverage and road topology.
3. Generate vector map tiles and routing graph artifacts.
4. Prepare searchable POI and address data.
5. Package, checksum, version, and test the offline artifacts.
6. Document attribution and comply with ODbL obligations.

## Routing
Routing is a separate subsystem. Valhalla and GraphHopper will be benchmarked for offline car routing, turn instructions, route recalculation, graph size, and Android integration before selection.

## Search
SQLite FTS5 is the initial candidate for offline search. Persian normalization, Arabic/Persian character variants, transliteration, and ranking need dedicated test cases.

## Satellite imagery
Satellite imagery is independent of OSM. Only sources whose license permits the intended offline storage and redistribution may be packaged. Evaluate provenance, resolution, zoom levels, geographic completeness, and total package size.

## Performance validation
Measure cold start, map frame stability, pan/zoom responsiveness, memory, storage, battery, search latency (including p95), and route computation on a documented reference device. Targets remain goals until measured.

## Status
Implemented in the Android foundation branch: Compose home screen, light/dark theme, MapLibre Android dependency, and an embedded MapView preview. Not yet implemented or verified: production offline map package, province-wide map data, satellite imagery, routing, route recalculation, offline search, voice instructions, and production performance targets. The Android project has not yet been built on a CI runner or physical device.
