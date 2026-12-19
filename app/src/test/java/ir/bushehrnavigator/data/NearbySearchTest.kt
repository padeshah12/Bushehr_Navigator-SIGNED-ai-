package ir.bushehrnavigator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbySearchTest {
    private fun p(name: String, lat: Double?, lon: Double?) = OfflinePlace(name, "x", latitude = lat, longitude = lon, categoryKey = "amenity:fuel")

    @Test fun eightCategoriesResolveToRealExploreKeys() {
        assertEquals(listOf("fuel", "restaurant", "cafe", "hotel", "parking", "shop", "park", "pharmacy"), NearbyCategories.all.map { it.id })
        NearbyCategories.all.forEach { assertTrue(it.id, it.keys.isNotEmpty()) }
        assertTrue("amenity:fuel" in NearbyCategories.byId("fuel")!!.keys)
        assertTrue("amenity:pharmacy" in NearbyCategories.byId("pharmacy")!!.keys)
        assertTrue("shop:supermarket" in NearbyCategories.byId("shop")!!.keys)
    }

    @Test fun distanceIsRight() {
        assertEquals(0.0, NearbySearch.distanceMeters(28.9, 50.8, 28.9, 50.8), 1e-6)
        // one degree of latitude is about 111.2 km
        assertEquals(111_195.0, NearbySearch.distanceMeters(28.0, 50.0, 29.0, 50.0), 300.0)
    }

    @Test fun rankSortsByDistanceAndDropsPlacesWithoutCoordinates() {
        val r = NearbySearch.rank(listOf(p("far", 29.5, 51.0), p("none", null, null), p("near", 28.901, 50.801), p("mid", 29.0, 50.9)), 28.9, 50.8, 10)
        assertEquals(listOf("near", "mid", "far"), r.map { it.place.name })
        assertTrue(r[0].distanceMeters < r[1].distanceMeters)
    }

    @Test fun rankHonoursLimit() {
        val many = (1..100).map { p("p$it", 28.9 + it * 0.001, 50.8) }
        assertEquals(60, NearbySearch.rank(many, 28.9, 50.8, 60).size)
    }

    @Test fun boxAroundContainsPointsInsideRadius() {
        val b = NearbySearch.boxAround(28.9, 50.8, 5000.0)
        assertTrue(b.contains(50.8, 28.9)); assertTrue(b.contains(50.8, 28.93)); assertTrue(!b.contains(50.8, 29.0))
        assertTrue(b.isValid)
    }
}
