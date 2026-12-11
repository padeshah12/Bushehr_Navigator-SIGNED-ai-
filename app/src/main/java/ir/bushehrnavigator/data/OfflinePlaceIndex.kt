package ir.bushehrnavigator.data

import android.content.ContentValues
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
    val updatedAt: String = ""
)

class OfflinePlaceIndex(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE $FTS_TABLE USING fts4(
                name, normalized_name, aliases, category, city,
                latitude, longitude, source, updated_at,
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
                (name, normalized_name, aliases, category, city, latitude, longitude, source, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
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
            "\"\${token.replace("\"", "\"\"")}\"*"
        }
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val results = mutableListOf<OfflinePlace>()
        readableDatabase.rawQuery(
            """
            SELECT name, category, city, aliases, latitude, longitude, source, updated_at
            FROM $FTS_TABLE
            WHERE $FTS_TABLE MATCH ?
            LIMIT ?
            """.trimIndent(),
            arrayOf(matchExpression, safeLimit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val latIndex = cursor.getColumnIndexOrThrow("latitude")
                val lonIndex = cursor.getColumnIndexOrThrow("longitude")
                results += OfflinePlace(
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    category = cursor.getString(cursor.getColumnIndexOrThrow("category")),
                    city = cursor.getString(cursor.getColumnIndexOrThrow("city")).orEmpty(),
                    aliases = cursor.getString(cursor.getColumnIndexOrThrow("aliases")).orEmpty(),
                    latitude = if (cursor.isNull(latIndex)) null else cursor.getDouble(latIndex),
                    longitude = if (cursor.isNull(lonIndex)) null else cursor.getDouble(lonIndex),
                    source = cursor.getString(cursor.getColumnIndexOrThrow("source")).orEmpty(),
                    updatedAt = cursor.getString(cursor.getColumnIndexOrThrow("updated_at")).orEmpty()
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
        private const val DATABASE_VERSION = 1
        private const val FTS_TABLE = "places_fts"
        private const val DEFAULT_LIMIT = 30
        private const val MAX_LIMIT = 100

        /** Normalize common Persian/Arabic spelling variants before indexing or querying. */
        internal fun normalizeForSearch(value: String): String {
            val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replace('ي', 'ی')
                .replace('ى', 'ی')
                .replace('ك', 'ک')
                .replace('ـ', " ")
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
