package ir.bushehrnavigator.data

import ir.bushehrnavigator.map.pack.GeoBounds
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The eight quick "Nearby" categories on the map screen. They reuse the raw OSM category keys of [PlaceCategories]
 * (the same data Explore lists), so there is one source of truth and nothing is invented here.
 */
data class NearbyCategory(val id: String, val titleFa: String, val keys: List<String>)

object NearbyCategories {
    private fun keysOf(vararg exploreTitles: String): List<String> =
        exploreTitles.flatMap { title ->
            PlaceCategories.groups.flatMap { it.items }.firstOrNull { it.titleFa == title }?.keys
                ?: error("Explore category '$title' does not exist")
        }

    val all: List<NearbyCategory> = listOf(
        NearbyCategory("fuel", "پمپ بنزین", keysOf("پمپ بنزین")),
        NearbyCategory("restaurant", "رستوران", keysOf("رستوران و فست‌فود")),
        NearbyCategory("cafe", "کافه", keysOf("کافه و قهوه‌خانه")),
        NearbyCategory("hotel", "هتل", keysOf("هتل و اقامتگاه")),
        NearbyCategory("parking", "پارکینگ", keysOf("پارکینگ")),
        NearbyCategory("shop", "فروشگاه", keysOf("خواربار و سوپرمارکت", "مراکز خرید و بازار", "پوشاک", "موبایل و لوازم برقی")),
        NearbyCategory("park", "پارک", keysOf("پارک و فضای سبز")),
        NearbyCategory("pharmacy", "داروخانه", keysOf("داروخانه"))
    )

    fun byId(id: String): NearbyCategory? = all.firstOrNull { it.id == id }
}

data class NearbyHit(val place: OfflinePlace, val distanceMeters: Double)

/** Pure geometry and ranking for nearby search (JVM-testable; no Android types). */
object NearbySearch {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = lat1 * PI / 180.0
        val p2 = lat2 * PI / 180.0
        val dp = p2 - p1
        val dl = (lon2 - lon1) * PI / 180.0
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(a)))
    }

    /** A box of about [radiusMeters] around a point. */
    fun boxAround(lat: Double, lon: Double, radiusMeters: Double): GeoBounds {
        val dLat = radiusMeters / 111_320.0
        val dLon = radiusMeters / (111_320.0 * max(0.05, cos(lat * PI / 180.0)))
        return GeoBounds(
            west = max(-180.0, lon - dLon), south = max(-90.0, lat - dLat),
            east = min(180.0, lon + dLon), north = min(90.0, lat + dLat)
        )
    }

    /**
     * Places that have real coordinates, nearest first to the reference point. Places without coordinates are dropped,
     * never given made-up ones. Equal distances keep a stable order (name).
     */
    fun rank(places: List<OfflinePlace>, refLat: Double, refLon: Double, limit: Int): List<NearbyHit> =
        places.mapNotNull { p ->
            val la = p.latitude ?: return@mapNotNull null
            val lo = p.longitude ?: return@mapNotNull null
            NearbyHit(p, distanceMeters(refLat, refLon, la, lo))
        }.sortedWith(compareBy<NearbyHit>({ it.distanceMeters }, { it.place.name })).take(limit)
}
