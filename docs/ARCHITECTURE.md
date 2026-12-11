# Initial Technical Architecture

## Application
- Android, Kotlin, Jetpack Compose.
- Separate presentation, domain, and data responsibilities.
- Explicit loading, error, and offline states.
- Light, dark, and system theme support.

## Map rendering
MapLibre Native is the current candidate for rendering vector and raster sources. It is a map renderer, not a routing engine.

Planned styles:
- **Street:** vector roads, labels, buildings, and points of interest.
- **Satellite:** licensed offline raster imagery.
- **Hybrid:** satellite imagery with road and label overlays.

## Offline data packaging
PMTiles and MBTiles are under evaluation. The app must manage package import/download, integrity checks, versioning, storage, and local source registration. Renderer support for a tile format is not the same as a complete offline package-management system.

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
This document describes intended architecture; it does not claim these subsystems are implemented.
