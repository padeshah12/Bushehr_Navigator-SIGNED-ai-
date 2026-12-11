# Offline place search

## Implemented foundation

`app/src/main/java/ir/bushehrnavigator/data/OfflinePlaceIndex.kt` provides a local SQLite FTS4 index. It has no network dependency and supports:

- Prefix matching for names, normalized names, aliases, categories and city names.
- Persian/Arabic normalization for `ي/ی` and `ك/ک`, diacritics, tatweel and zero-width formatting characters.
- English case normalization.
- Atomic replacement of the indexed region's rows.
- Coordinate validation, result limits, source and update metadata.

The API is intentionally data-source agnostic. A future importer must supply reviewed, licensed place records from the Bushehr regional dataset; this index does not invent missing streets or POIs.

## Kotlin usage

```kotlin
val index = OfflinePlaceIndex(context)
index.replaceAll(
    listOf(
        OfflinePlace(
            name = "برازجان",
            category = "city",
            aliases = "Borazjan",
            source = "reviewed-regional-package",
            updatedAt = "YYYY-MM-DD"
        )
    )
)
val results = index.search("برازجان")
```

Run database operations off the main thread. Close the helper when its owning repository is disposed.

## Current limits

- The index schema and normalizer are implemented; the province-wide place dataset has not yet been imported.
- Search UI wiring, ranking, transliteration and p95 latency measurements remain future work.
- Tests currently target text normalization. Android SQLite FTS behavior and bulk-import performance still require emulator/device tests.
- Every imported record must retain source, update date and licensing/attribution metadata.
