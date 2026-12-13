package ir.bushehrnavigator.map.schema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileFeatureMapperTest {
    @Test
    fun mapsARoadSegment() {
        val road = TileFeatureMapper.road(
            mapOf("class" to "primary", "name" to "بلوار ساحلی", "name:latin" to "Sahel Blvd", "oneway" to 1, "brunnel" to "bridge", "ref" to "96")
        )!!
        assertEquals(RoadClass.PRIMARY, road.roadClass)
        assertEquals("بلوار ساحلی", road.name)
        assertEquals("Sahel Blvd", road.latinName)
        assertTrue(road.oneway)
        assertEquals(Brunnel.BRIDGE, road.brunnel)
        assertEquals("96", road.ref)
    }

    @Test
    fun unknownRoadClassIsOtherNotAGuess() {
        val road = TileFeatureMapper.road(mapOf("class" to "teleporter"))!!
        assertEquals(RoadClass.OTHER, road.roadClass)
        assertFalse(road.roadClass.carAccessible)
        assertFalse(road.oneway)
        assertNull(road.brunnel)
    }

    @Test
    fun roadWithoutClassIsDropped() {
        assertNull(TileFeatureMapper.road(mapOf("name" to "x")))
    }

    @Test
    fun carAccessibilityFollowsTheClass() {
        assertTrue(RoadClass.MOTORWAY.carAccessible)
        assertTrue(RoadClass.SERVICE.carAccessible)
        assertFalse(RoadClass.PATH.carAccessible)
        assertFalse(RoadClass.TRACK.carAccessible)
    }

    @Test
    fun mapsAPlace() {
        val place = TileFeatureMapper.place(mapOf("class" to "city", "name" to "بوشهر", "name_en" to "Bushehr", "rank" to 3))!!
        assertEquals(PlaceKind.CITY, place.kind)
        assertEquals("بوشهر", place.name)
        assertEquals("Bushehr", place.latinName)
        assertEquals(3, place.rank)
    }

    @Test
    fun unnamedOrUnrecognisedPlacesAreDropped() {
        assertNull(TileFeatureMapper.place(mapOf("class" to "village")))
        assertNull(TileFeatureMapper.place(mapOf("class" to "galaxy", "name" to "x")))
        assertNull(TileFeatureMapper.place(mapOf("class" to "town", "name" to "  ")))
    }
}
