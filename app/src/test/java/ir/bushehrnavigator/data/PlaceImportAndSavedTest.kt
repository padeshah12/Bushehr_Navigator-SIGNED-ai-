package ir.bushehrnavigator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceImportAndSavedTest {
    private val village = """{"name":"روستای آزمایش","category":"place:village","city":"","aliases":"Test | تست","latitude":28.6,"longitude":50.6,"source":"OSM","updatedAt":"2026-12-17","osmId":"n42","nameKey":"name"}"""

    @Test
    fun parsesARecordWithItsOsmId() {
        val place = PlaceImport.parseLine(village)!!
        assertEquals("روستای آزمایش", place.name)
        assertEquals("place:village", place.categoryKey)
        assertEquals("n42", place.osmId)
        assertEquals(28.6, place.latitude!!, 0.0)
    }

    @Test
    fun rejectsBlankNamesAndBadCoordinates() {
        assertNull(PlaceImport.parseLine("""{"name":" ","category":"road","latitude":28,"longitude":50}"""))
        assertNull(PlaceImport.parseLine("""{"name":"x","category":"road","latitude":128,"longitude":50}"""))
        assertNull(PlaceImport.parseLine("""{"name":"x","category":"road"}"""))
        assertNull(PlaceImport.parseLine(""))
    }

    @Test
    fun savedPlacesRoundTripWithCoordinates() {
        val saved = SavedPlace.from(PlaceImport.parseLine(village)!!)!!
        val back = SavedPlacesCodec.decode(SavedPlacesCodec.encode(listOf(saved)))
        assertEquals(listOf(saved), back)
        assertEquals("n42", back[0].id)
    }

    @Test
    fun toggleAddsThenRemoves() {
        val saved = SavedPlace.from(PlaceImport.parseLine(village)!!)!!
        val once = SavedPlacesCodec.toggle(emptyList(), saved)
        assertEquals(1, once.size)
        assertTrue(SavedPlacesCodec.toggle(once, saved).isEmpty())
    }

    @Test
    fun brokenSavedTextGivesAnEmptyList() {
        assertTrue(SavedPlacesCodec.decode("not json").isEmpty())
        assertTrue(SavedPlacesCodec.decode(null).isEmpty())
    }

    @Test
    fun everyExploreItemHasKeysAndALabel() {
        PlaceCategories.groups.flatMap { it.items }.forEach { assertTrue(it.titleFa, it.keys.isNotEmpty()) }
        assertEquals("روستا", PlaceCategories.labelFa("place:village"))
        assertNotNull(PlaceCategories.labelFa("amenity:pharmacy"))
        assertEquals("داروخانه", PlaceCategories.labelFa("amenity:pharmacy"))
    }

    @Test
    fun settlementsRankBeforeRoads() {
        assertTrue(OfflinePlaceIndex.categoryRank("place:city") < OfflinePlaceIndex.categoryRank("place:village"))
        assertTrue(OfflinePlaceIndex.categoryRank("amenity:cafe") < OfflinePlaceIndex.categoryRank("road"))
    }
}
