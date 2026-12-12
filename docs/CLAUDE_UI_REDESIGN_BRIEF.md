# Claude Handoff — Bushehr Navigator UI Redesign

## Assignment

Claude is the designated implementation owner for the visual redesign of Bushehr Navigator. Redesign the Android app UI across all screens using the product's approved Apple Maps iOS 26 / Liquid Glass-inspired visual direction.

This is a design-language inspiration, not a request to copy Apple's proprietary assets, icons, source code, or exact interface artwork.

## Source of truth

Read these files before changing code:
- `docs/UI_DESIGN_SYSTEM.md`
- `README.md`
- `docs/PRODUCT_SPEC.md` (if present)

The design-system document is the approved source of truth for visual direction and behavior.

## Scope

Redesign all user-facing areas, not only the map:
- Main map screen and floating map controls
- Search and search results
- Explore categories and subcategories
- Saved places
- Settings, including light/dark theme
- Route preview and active turn-by-turn navigation UI
- Empty, loading, error, and offline/unavailable states

The active navigation screen must follow the Apple Maps-inspired guidance pattern specified in `docs/UI_DESIGN_SYSTEM.md`: floating next-maneuver guidance near the top and a translucent journey/ETA panel near the bottom, keeping the map visible.

Use the approved discovery taxonomy in the design-system document. Category screens must be structured to connect to real place data; do not fabricate place results.

## Implementation constraints

- Preserve existing application architecture and working behavior.
- Keep the app in Kotlin, Jetpack Compose, and Material 3 unless a strong technical reason is documented.
- Reuse existing navigation, search, saved-place, and theme state rather than replacing working features with static mockups.
- Do not claim that offline maps, place datasets, routing, or voice guidance work unless the corresponding feature is actually implemented and verified.
- Keep offline-first behavior. Do not introduce mandatory network dependencies.
- Liquid Glass effects must preserve legibility, contrast, accessibility, and performance on mid-range Android devices.
- Provide reduced-motion-friendly behavior and respect system font scaling.
- Avoid excessive blur/transparency that obscures map labels or navigation instructions.
- Do not add proprietary Apple assets or copy Apple branding.

## Expected delivery

1. Implement the redesign in the existing Android app.
2. Keep changes focused and explain major design/architecture decisions.
3. Add or update UI tests where practical.
4. Run unit tests and Android debug build.
5. Provide a concise implementation report listing:
   - Screens redesigned
   - Components added or changed
   - Existing functionality preserved
   - Known limitations and unfinished items
   - Build/test results
6. Submit changes on a dedicated branch or pull request; do not overwrite unrelated map/data pipeline work.

## Acceptance criteria

- The entire app has one coherent Liquid Glass-inspired visual identity.
- Map remains the visual focus on the map and navigation screens.
- Top maneuver guidance and bottom journey panel are clear and responsive.
- Light and dark themes both receive complete visual treatment.
- Search, Explore, Saved, and Settings remain functional.
- UI clearly distinguishes implemented features from placeholders or unavailable offline data.
- Build and tests pass.
