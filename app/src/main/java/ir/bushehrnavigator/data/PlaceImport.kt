package ir.bushehrnavigator.data

import android.content.Context
import ir.bushehrnavigator.map.pack.InstalledPackage
import org.json.JSONObject
import java.io.File

/** Reads the package's places.jsonl into the search index. Nothing here invents or edits a record. */
object PlaceImport {
    private const val PREFS = "bushehr_places_import"
    private const val KEY = "imported"

    /** One JSONL line; null when the line is not a usable record (blank name, bad coordinates). */
    fun parseLine(line: String): OfflinePlace? {
        if (line.isBlank()) return null
        val o = JSONObject(line)
        val name = o.optString("name").trim()
        val key = o.optString("category").trim()
        if (name.isEmpty() || key.isEmpty()) return null
        if (!o.has("latitude") || !o.has("longitude")) return null
        val lat = o.getDouble("latitude")
        val lon = o.getDouble("longitude")
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return OfflinePlace(
            name = name,
            category = key,
            city = o.optString("city"),
            aliases = o.optString("aliases"),
            latitude = lat,
            longitude = lon,
            source = o.optString("source"),
            updatedAt = o.optString("updatedAt"),
            osmId = o.optString("osmId"),
            categoryKey = key
        )
    }

    fun parseFile(file: File): Pair<List<OfflinePlace>, Int> {
        val out = ArrayList<OfflinePlace>()
        var skipped = 0
        file.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isBlank()) continue
                val place = runCatching { parseLine(line) }.getOrNull()
                if (place == null) skipped++ else out += place
            }
        }
        return out to skipped
    }

    /** Identifies exactly which package file the index was built from. */
    fun importKey(pkg: InstalledPackage): String? {
        val spec = pkg.manifest.layers.places
        return if (spec.included) "${pkg.manifest.packageId}@${pkg.manifest.version}:${spec.sha256}" else null
    }

    /**
     * Fills the index from the installed package unless it already holds that exact package's places.
     * Returns the number of places in the index afterwards (0 when the package has no places layer).
     */
    fun ensureImported(context: Context, index: OfflinePlaceIndex, pkg: InstalledPackage?): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (pkg == null) return index.count()
        val key = importKey(pkg)
        if (key == null) {
            // package without places: an index left over from another package must not keep answering
            if (prefs.getString(KEY, null) != null) {
                index.replaceAll(emptyList())
                prefs.edit().remove(KEY).apply()
            }
            return 0
        }
        if (prefs.getString(KEY, null) == key && index.count() > 0) return index.count()
        val (places, _) = parseFile(pkg.placesFile!!)
        index.replaceAll(places)
        prefs.edit().putString(KEY, key).apply()
        return index.count()
    }
}
