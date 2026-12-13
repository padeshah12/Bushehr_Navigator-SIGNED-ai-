# Native map renderer

Bushehr Navigator hosts the MapLibre Native Android MapView beneath its Jetpack Compose interface.

## Current foundation

- MapLibre is initialized once in MainActivity before Compose creates a MapView.
- The Compose host forwards start, resume, pause and stop lifecycle events and destroys the view when it leaves composition.
- The initial camera targets Bushehr city.
- Light and dark base styles are bundled as JSON and contain no network-backed sources.
- Compose controls and Liquid Glass surfaces render above the native map view.

## Offline package rendering

When a valid package is installed the style comes from the package and tiles are read from its local PMTiles file (`pmtiles://file://`). See `OFFLINE_MAP_PACKAGE.md`. Without a package the map shows only a background and the screen states that the package is missing.

## Important data status

The empty background styles below are used only when no package is installed.


The bundled styles currently contain only a background layer. They prove that the native renderer is connected; they do **not** contain roads, labels, coastlines, POIs or routing data. The screen must continue to communicate that the offline map package is not installed.

The next map-data milestone is to package a legally usable, reviewed Bushehr-province vector tile set and a matching local style. Do not add a remote tile URL as a shortcut: the app's offline-first promise must remain intact. Note that the merged APK still receives the INTERNET permission from the MapLibre SDK; see `OFFLINE_MAP_PACKAGE.md`.

## Lifecycle

MapLibreMapSurface owns its MapView for the lifetime of the Compose destination. It forwards lifecycle events and releases the native view on disposal to avoid leaking its renderer when users switch tabs.
