# Apple Maps iOS 26 UX/UI Audit — Bushehr Navigator

Audit date: 2026-12-12  
Scope: Apple Maps iOS 26 public feature set and Apple Liquid Glass guidance, compared with the current Android Compose implementation in this repository. This is a product/design audit, not a claim that Apple proprietary implementation details are available.

## 1. Reference principles

Apple describes Liquid Glass as a dynamic material for the **functional layer**: navigation, controls, toolbars, tab bars, sidebars and transient controls. It should float above the content and let the content remain the focus. Apple explicitly advises against applying Liquid Glass to the content layer or applying custom glass effects everywhere. Use regular glass for text-heavy controls and clear glass only over visually rich backgrounds; preserve contrast and account for reduced transparency/accessibility settings.

References:
- https://developer.apple.com/design/human-interface-guidelines/materials
- https://developer.apple.com/documentation/technologyoverviews/liquid-glass
- https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass
- https://www.apple.com/newsroom/2025/06/apple-introduces-a-delightful-and-elegant-new-software-design/
- https://support.apple.com/en-gb/guide/iphone/iphcfb5f5bc6/26/ios/26
- https://support.apple.com/guide/iphone/set-up-maps-iph10d7bdf26/445
- https://apps.apple.com/us/app/apple-maps/id915056765

## 2. Apple Maps capability and UX inventory to use as product benchmark

### Map canvas and map modes
- Map is the primary full-screen content, not a card or placeholder.
- Explore/standard, driving, transit and satellite map views; selected regions may include richer 3D terrain, roads, trees, buildings, landmarks and elevation.
- 2D/3D camera behavior, pitch/rotation, compass and recenter/follow-location controls.
- Map labels, road hierarchy, POI symbols, traffic and incident overlays where supported by available data.
- Controls float above the map and must not obstruct critical intersections or route geometry.

### Search and place discovery
- Search entry is visually prominent and available from the map.
- Search suggestions, category discovery, recent searches and place results.
- Place cards with name, category, address, hours, ratings, photos, actions and other data only when available.
- Nearby discovery and curated Guides/collections.
- Place details and map selection should form a continuous flow; selecting a result focuses the map and opens its place card.
- Search history/visited places should be privacy-conscious and user-controllable.

### Routes and navigation
- Route preview before starting: destination, alternatives, ETA, duration, distance and route differences.
- Active turn-by-turn guidance with a compact maneuver banner, large maneuver symbol, next road/street name and distance to maneuver.
- Persistent trip summary with ETA, remaining time and distance.
- Voice guidance controls, mute/unmute and route overview/exit.
- Rerouting and clear off-route state; arrival state and destination details.
- Traffic-aware routing, hazards/incidents and lane guidance only if reliable data/services exist. Never fake live traffic offline.
- Driving, walking, cycling and transit profiles only when corresponding routing graphs and policies are implemented.
- Offline Maps on Apple can download selected areas and support offline map viewing and supported turn-by-turn directions; place-card details available offline may be limited. This is the benchmark for our offline package manager, not evidence that our app currently has this capability.

### Places, library and personalization
- Saved places/collections, guides, recent/visited places.
- Place sharing and user organization.
- Preferred routes/predicted destinations are optional personalization; if adopted, must be opt-in, transparent and locally privacy-preserving.

### Additional Apple Maps features (region/device dependent)
- Transit directions and live transit updates.
- Cycling routes with elevation details.
- Walking directions and AR walking guidance in supported areas.
- Look Around / immersive ground-level exploration in supported areas.
- 3D globe/terrain and detailed city experiences in supported areas.
These are not mandatory for the first Bushehr release. Mark each as unavailable unless we have lawful data, a compatible renderer and tested implementation.

## 3. Current repository implementation audit

Inspected:
- app/src/main/java/ir/bushehrnavigator/MainActivity.kt
- app/src/main/java/ir/bushehrnavigator/ui/theme/Theme.kt
- app/build.gradle.kts
- docs/UI_DESIGN_SYSTEM.md

Current state:
- Jetpack Compose + Material 3; MapLibre Android SDK 13.8.0 dependency exists.
- MainActivity currently renders a designed placeholder instead of a MapLibre MapView. It explicitly says offline map package is not installed.
- Main screen has a read-only search field, a placeholder map surface, category shortcut and a guidance preview.
- Guidance banner is explicitly marked as a demo; no live route engine supplies maneuver data.
- Explore has the requested top-level categories and subcategories, but selecting a category only forwards its text to the existing search screen. Category-to-real-POI query mapping and dataset are not yet present.
- Search uses OfflinePlaceIndex and runs query work on Dispatchers.IO. Actual province-wide data is not yet bundled/imported.
- Saved currently persists place names in SharedPreferences, not stable place IDs/full records.
- Settings currently exposes a simple dark-mode boolean. It does not yet provide System/Light/Dark choice or actual map download/storage/voice/language settings.
- GlassPanel is a translucent tinted surface with border and rounded corners. It is not true Apple Liquid Glass: no backdrop blur/refraction, dynamic sampling, scroll-edge transition or adaptive glass variants. Current whole-page scaffold and screen composition are not edge-to-edge map-first.
- Bottom NavigationBar is standard Material 3 with a mostly opaque surface; it is not a floating/transient glass tab bar.
- AppHeader remains visible on the map screen and takes vertical space that should be given to the map.
- Map screen currently puts map placeholder inside a rounded rectangle/card. Target should be edge-to-edge map canvas with floating overlays.
- No full place details screen, route preview, active route engine, traffic, transit, cycling, offline package manager, 3D buildings, satellite/hybrid tiles or Look Around equivalent is implemented.
- Theme defaults to light rather than following system; only a boolean switch is exposed. Accessibility/reduced-transparency options are not wired.

## 4. Design implementation requirements (Android adaptation, not literal iOS cloning)

### Global shell
- Make the map edge-to-edge and the dominant surface.
- Remove persistent page header from the map canvas; use compact floating search/control clusters.
- Use a floating glass navigation surface with clear selected state; allow it to compact/hide contextually while navigating, but preserve reachability.
- Use consistent shapes, spacing, icon weight, typography, touch targets and motion across every screen.
- Keep content surfaces mostly standard/material; reserve glass for controls/navigation layers.

### Glass material system
Create reusable Compose components/tokens for:
- regular glass: readable, text-heavy panels and sheets;
- clear glass: short controls over visually rich map imagery;
- prominent glass: one primary action only where necessary;
- standard content surfaces for lists/forms/cards.
Implement blur only where platform/performance supports it; fallback to translucent scrim + tonal surface + subtle border. Never imply blur/refraction is identical to iOS.
Support light/dark, increased contrast/reduced transparency and reduced motion. Ensure legibility over both bright satellite and dark vector maps.

### Map screen
- Real MapLibre map fills the screen.
- Floating search pill at top with suggestions/results overlay.
- Floating map controls: location/follow, compass, layers, optional zoom; controls must be reachable and not overlap one another.
- Bottom discovery sheet with collapsed/half/expanded states and drag handle.
- Category chips/shortcuts and nearby places.
- Map layer selector for vector/terrain/satellite/hybrid only when the corresponding licensed offline tile data exists.
- Place markers and selected-place card.
- Map loading, no-package, package-corrupt, permission-denied and no-GPS states.

### Search and place cards
- Search must query actual offline index and support Persian/Arabic normalization + English.
- Category filters must map to normalized OSM/POI tags and show truthful empty states.
- Place card should show only real fields; actions include save, directions, share/copy coordinates where supported.
- Save stable IDs and metadata, not just display names.

### Explore
- Implement Shopping, Things to do, Food & Drink, Services as category groups.
- Subcategories use real category identifiers and aliases, not just UI labels.
- Category selection filters map/search data and returns matching places.
- Keep category browsing compact and scannable.

### Navigation
- Route preview sheet with alternatives and summary.
- Active navigation: compact floating top maneuver glass card, bottom trip-summary glass panel, map remains visible.
- Maneuver updates driven by actual route progress; never show sample turn text in production.
- Voice controls reflect real audio state; English TTS only when implemented.
- Explicit states for no route, rerouting, off-route, GPS unavailable and arrival.
- No traffic/live incident claims without a real data source.

### Library / Saved
- Saved places, collections, recent searches and optional visited places.
- Persist stable IDs and full place references.
- Empty, loading and error states.

### Settings
- Appearance: System / Light / Dark.
- Map preferences and installed offline regions.
- Storage use, update date, delete/re-download package.
- Navigation: voice language (English), voice volume/mute, route preferences only if supported.
- Privacy controls for recent/visited history.
- Accessibility: reduced motion, increased contrast/reduced transparency.

## 5. Offline map quality and data requirements

- MapLibre dependency alone does not provide an offline map. Integrate and test a real local tile source / managed offline region.
- Select an offline format and renderer path based on verified Android SDK support, package size, update strategy, attribution and license. Do not assume PMTiles and MapLibre OfflineManager are interchangeable.
- Province-wide coverage includes cities, towns, villages, roads, islands, ports and coast. Validate geometry before clipping; current boundary discrepancy remains unresolved and the boundary approval gate must not be bypassed.
- Define zoom-level coverage and minimum feature detail. Fine zoom requires actual source data at sufficient scale; do not promise building-level detail where OSM/imagery lacks it.
- OSM-derived data must retain ODbL attribution and comply with share-alike obligations. Satellite imagery requires explicit offline redistribution rights; do not package scraped/copyrighted basemaps.
- Offline acceptance test: install/download package, enable Airplane Mode, cold-start app, pan/zoom, search, open POI, calculate/recalculate route and use voice guidance without network (for every feature claimed as offline).
- Test package corruption, insufficient storage, interrupted download, version migration and update rollback.

## 6. Priority order

P0 — True full-screen MapLibre canvas and robust offline tile package architecture; map remains useful with Airplane Mode after package install.  
P0 — Rebuild map screen as map-first Apple Maps-inspired UI with high-quality adaptive glass controls.  
P0 — Build a reusable Liquid Glass-inspired design system for all app surfaces (regular/clear variants, dark/light, accessibility).  
P1 — Place search, category mapping, real POI data, place detail card, saved-place IDs.  
P1 — Route preview and active navigation UI connected to actual routing engine/progress.  
P2 — Layer modes, terrain/3D, satellite/hybrid only with licensed data; transit/cycling/Look Around only when data and implementation exist.  
P2 — Guides, visited places and personalization with privacy controls.

## 7. Definition of done

- Build and unit tests pass.
- Screenshot review on small/large phone sizes and light/dark modes.
- Map controls do not overlap; all touch targets and text remain accessible.
- UI glass is applied to functional layer only; map and place content remain visually clear.
- No placeholder map or sample route is represented as real.
- Offline claims pass the Airplane Mode acceptance test.
- OSM/imagery attribution and licensing are documented.
- Boundary audit approval gate remains enforced.
