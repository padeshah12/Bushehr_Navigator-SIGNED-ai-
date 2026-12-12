# Technical Architecture

## Application
- Android, Kotlin, Jetpack Compose.
- Separate presentation, domain, and data responsibilities.
- Explicit loading, error, and offline states.
- Light, dark, and system theme support.

## Map rendering — selected engine
MapLibre Native Android is the selected map renderer. The Android SDK is pinned to **13.8.0** in the app module. It renders vector and raster map sources; it is not itself a routing engine, map-data provider, or satellite-imagery license.

The app currently embeds a MapLibre MapView in the Compose home screen and centers the preview on Bushehr Province. The preview style currently uses the public MapLibre demo style and therefore requires internet access. It is for integration testing only and is **not** the production/offline map source.

Planned styles:
- **Street:** locally packaged vector roads, labels, buildings, and points of interest.
- **Satellite:** licensed offline raster imagery.
- **Hybrid:** satellite imagery with local road and label overlays.

## Offline data packaging
PMTiles and MBTiles are the current packaging candidates. MapLibre Android can read PMTiles sources from local device files, but PMTiles sources do not provide offline pack downloads or caching. The app must manage package import/download, integrity checks, versioning, storage, and local source registration itself. Renderer support for a tile format is not a complete offline package-management system.

## Geographic data pipeline
The first Street-map build tooling is in `scripts/download-iran-osm.sh` and `scripts/build-street-map.sh`; boundary QA is documented in `docs/BOUNDARY_QA.md` and measured by `scripts/audit-bushehr-boundary.py`; see `docs/OFFLINE_STREET_MAP.md`. It downloads the Geofabrik Iran PBF, clips it using the committed OSM-derived Bushehr boundary candidate (pending independent OCHA comparison and human approval) with a configurable 15 km buffer, generates vector MBTiles with Planetiler, converts to PMTiles, and verifies the archive. The checked-in boundary is an OSM-derived candidate with provenance notes; it is not treated as a legally authoritative or independently verified production boundary.

Remaining work: validate geographic coverage and road topology, confirm tile-layer/style compatibility, prepare searchable POI/address data, package/checksum/version artifacts, and document ODbL attribution obligations.

## Routing
Routing is a separate subsystem. Valhalla and GraphHopper will be benchmarked for offline car routing, turn instructions, route recalculation, graph size, and Android integration before selection.

## Search
An initial local SQLite FTS4 place index is implemented in `app/src/main/java/ir/bushehrnavigator/data/OfflinePlaceIndex.kt`. It supports prefix matching across names, aliases, categories and city names, and normalizes Persian/Arabic character variants. A gated build-time OSM import pipeline now exports named settlements, services, shops, tourism features and named roads to JSONL (`scripts/export-osm-places.sh` and `scripts/convert-osm-places.py`). The pipeline is protected by the unresolved human boundary-approval gate. The province-wide dataset has not yet been generated or bundled; a streaming Android importer, UI wiring, ranking, transliteration and on-device performance validation remain outstanding. Four Persian/English normalization unit tests passed in GitHub Actions on 11 Dec 2026. The same workflow also assembles a debug APK; the debug APK assembly and artifact upload succeeded on 11 Dec 2026 (workflow run 48835169861).

## Satellite imagery
Satellite imagery is independent of OSM. Only sources whose license permits the intended offline storage and redistribution may be packaged. Evaluate provenance, resolution, zoom levels, geographic completeness, and total package size.

## Performance validation
Measure cold start, map frame stability, pan/zoom responsiveness, memory, storage, battery, search latency (including p95), and route computation on a documented reference device. Targets remain goals until measured.

## Status
Implemented in the Android foundation branch: Compose home screen, light/dark theme, MapLibre Android dependency, and an embedded MapView preview. Not yet implemented or verified: production offline map package and renderer integration, province-wide place dataset/importer and search UI, satellite imagery, routing, route recalculation, voice instructions, and production performance targets. The Android project builds successfully on GitHub Actions; installation and runtime behavior still require emulator and physical-device validation.
