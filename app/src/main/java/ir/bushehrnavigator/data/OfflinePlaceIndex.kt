package ir.bushehrnavigator.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.Normalizer
import java.util.Locale

/** Local full-text index. It never performs network access. */
data class OfflinePlace(
    val name: String,
    val category: String,
    val city: String = "",
    val aliases: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val source: String = "",
    val updatedAt: String = "",
    /** OpenStreetMap object id ("n123", "w456", "r789"); the evidence trail of a record. Empty for hand-made test data. */
    val osmId: String = "",
    /** Raw category as imported, e.g. "amenity:pharmacy" or "place:village". */
    val categoryKey: String = category
)

class OfflinePlaceIndex(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE $FTS_TABLE USING fts4(
                name, normalized_name, aliases, category, city,
                latitude, longitude, source, updated_at, osm_id, category_key,
                tokenize=unicode61
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $FTS_TABLE")
        onCreate(db)
    }

    /** Replace the whole regional index atomically. */
    fun replaceAll(places: List<OfflinePlace>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(FTS_TABLE, null, null)
            val statement = db.compileStatement(
                """
                INSERT INTO $FTS_TABLE
                (name, normalized_name, aliases, category, city, latitude, longitude, source, updated_at, osm_id, category_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            )
            try {
                for (place in places) {
                    require(place.name.isNotBlank()) { "Place name must not be blank" }
                    require(place.category.isNotBlank()) { "Place category must not be blank" }
                    require(
                        (place.latitude == null && place.longitude == null) ||
                            (place.latitude != null && place.longitude != null &&
                                place.latitude in -90.0..90.0 && place.longitude in -180.0..180.0)
                    ) { "Coordinates must both be absent or within valid ranges" }

                    statement.clearBindings()
                    statement.bindString(1, place.name.trim())
                    statement.bindString(2, normalizeForSearch(place.name))
                    statement.bindString(3, normalizeForSearch(place.aliases))
                    statement.bindString(4, normalizeForSearch(place.category))
                    statement.bindString(5, normalizeForSearch(place.city))
                    if (place.latitude == null) statement.bindNull(6)
                    else statement.bindDouble(6, place.latitude)
                    if (place.longitude == null) statement.bindNull(7)
                    else statement.bindDouble(7, place.longitude)
                    statement.bindString(8, place.source)
                    statement.bindString(9, place.updatedAt)
                    statement.bindString(10, place.osmId)
                    statement.bindString(11, place.categoryKey)
                    statement.executeInsert()
                }
            } finally {
                statement.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Prefix search across Persian/English names, aliases, categories and city names. */
    fun search(rawQuery: String, limit: Int = DEFAULT_LIMIT): List<OfflinePlace> {
        val tokens = normalizeForSearch(rawQuery)
            .split(' ')
            .filter { it.isNotBlank() }
            .distinct()
        if (tokens.isEmpty()) return emptyList()

        val matchExpression = tokens.joinToString(" AND ") { token ->
            "\"${token.replace("\"", "\"\"")}\"*"
        }
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val wanted = normalizeForSearch(rawQuery)
        val candidates = query(
            """
            SELECT $COLUMNS FROM $FTS_TABLE WHERE $FTS_TABLE MATCH ? LIMIT ?
            """.trimIndent(),
            arrayOf(matchExpression, CANDIDATES.toString())
        )
        // An FTS match has no useful order: settlements first, exact names before prefixes, shorter names first.
        return candidates
            .sortedWith(
                compareBy<OfflinePlace>(
                    { if (normalizeForSearch(it.name) == wanted) 0 else 1 },
                    { categoryRank(it.categoryKey) },
                    { it.name.length },
                    { it.name }
                )
            )
            .take(safeLimit)
    }

    /** All places whose raw category is one of [categoryKeys] (e.g. "amenity:pharmacy"), nearest-name order. */
    fun searchCategory(categoryKeys: Collection<String>, limit: Int = MAX_LIMIT): List<OfflinePlace> {
        if (categoryKeys.isEmpty()) return emptyList()
        val marks = categoryKeys.joinToString(",") { "?" }
        return query(
            "SELECT $COLUMNS FROM $FTS_TABLE WHERE category_key IN ($marks) LIMIT ?",
            (categoryKeys.toList() + limit.coerceIn(1, MAX_LIMIT).toString()).toTypedArray()
        ).sortedBy { it.name }
    }

    /**
     * Places of the given raw categories whose real coordinates fall inside [box]. Rows without coordinates never match.
     * Numeric comparison goes through CAST because the FTS table stores its columns without a type.
     */
    fun searchCategoryInBox(categoryKeys: Collection<String>, box: ir.bushehrnavigator.map.pack.GeoBounds, limit: Int = BOX_LIMIT): List<OfflinePlace> {
        if (categoryKeys.isEmpty()) return emptyList()
        val marks = categoryKeys.joinToString(",") { "?" }
        val args = categoryKeys.toList() + listOf(box.south, box.north, box.west, box.east).map { it.toString() } + limit.coerceIn(1, BOX_LIMIT).toString()
        return query(
            "SELECT $COLUMNS FROM $FTS_TABLE WHERE category_key IN ($marks) " +
                "AND CAST(latitude AS REAL) BETWEEN CAST(? AS REAL) AND CAST(? AS REAL) " +
                "AND CAST(longitude AS REAL) BETWEEN CAST(? AS REAL) AND CAST(? AS REAL) LIMIT ?",
            args.toTypedArray()
        )
    }

    /** Number of places per raw category key, used by Explore so that an empty category says so. */
    fun countsByCategory(): Map<String, Int> {
        val out = HashMap<String, Int>()
        readableDatabase.rawQuery("SELECT category_key, COUNT(*) FROM $FTS_TABLE GROUP BY category_key", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getInt(1)
        }
        return out
    }

    private fun query(sql: String, args: Array<String>): List<OfflinePlace> {
        val results = mutableListOf<OfflinePlace>()
        readableDatabase.rawQuery(sql, args).use { cursor ->
            val lat = cursor.getColumnIndexOrThrow("latitude")
            val lon = cursor.getColumnIndexOrThrow("longitude")
            while (cursor.moveToNext()) {
                val key = cursor.getString(cursor.getColumnIndexOrThrow("category_key")).orEmpty()
                results += OfflinePlace(
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    category = cursor.getString(cursor.getColumnIndexOrThrow("category")),
                    city = cursor.getString(cursor.getColumnIndexOrThrow("city")).orEmpty(),
                    aliases = cursor.getString(cursor.getColumnIndexOrThrow("aliases")).orEmpty(),
                    latitude = if (cursor.isNull(lat)) null else cursor.getDouble(lat),
                    longitude = if (cursor.isNull(lon)) null else cursor.getDouble(lon),
                    source = cursor.getString(cursor.getColumnIndexOrThrow("source")).orEmpty(),
                    updatedAt = cursor.getString(cursor.getColumnIndexOrThrow("updated_at")).orEmpty(),
                    osmId = cursor.getString(cursor.getColumnIndexOrThrow("osm_id")).orEmpty(),
                    categoryKey = key
                )
            }
        }
        return results
    }

    fun count(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $FTS_TABLE", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    companion object {
        private const val DATABASE_NAME = "bushehr_places.db"
        private const val DATABASE_VERSION = 2
        private const val FTS_TABLE = "places_fts"
        private const val DEFAULT_LIMIT = 30
        private const val MAX_LIMIT = 100
        private const val BOX_LIMIT = 3000
        private const val CANDIDATES = 600
        private const val COLUMNS =
            "name, category, city, aliases, latitude, longitude, source, updated_at, osm_id, category_key"

        /** Lower is shown first: cities and towns, then villages, then everything else, roads last. */
        internal fun categoryRank(key: String): Int = when {
            key == "place:city" -> 0
            key == "place:town" -> 1
            key == "place:village" -> 2
            key == "place:hamlet" -> 3
            key.startsWith("place:") -> 4
            key == "road" -> 9
            else -> 5
        }

        /** Normalize common Persian/Arabic spelling variants before indexing or querying. */
        internal fun normalizeForSearch(value: String): String {
            val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replace('ي', 'ی')
                .replace('ى', 'ی')
                .replace('ك', 'ک')
                .replace("ـ", "")
                .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
                .replace(Regex("[\\u200C\\u200F\\uFEFF]"), " ")
                .lowercase(Locale.ROOT)
            return normalized
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
                .replace(Regex("\\s+"), " ")
        }
    }
}
