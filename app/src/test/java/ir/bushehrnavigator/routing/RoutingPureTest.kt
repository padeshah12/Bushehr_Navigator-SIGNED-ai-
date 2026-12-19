package ir.bushehrnavigator.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPureTest {

    // Reference encoder (standard polyline algorithm, precision 6) so decode6 is checked against an independent implementation.
    private fun encode6(points: List<Pair<Double, Double>>): String {
        val sb = StringBuilder(); var pl = 0; var pn = 0
        fun put(v: Int) { var x = if (v < 0) (v shl 1).inv() else v shl 1
            while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f)) + 63).toChar()); x = x shr 5 }
            sb.append((x + 63).toChar()) }
        for ((la, lo) in points) { val a = Math.round(la * 1e6).toInt(); val b = Math.round(lo * 1e6).toInt(); put(a - pl); put(b - pn); pl = a; pn = b }
        return sb.toString()
    }

    @Test fun polylineRoundTrip() {
        val pts = listOf(28.9684 to 50.8385, 28.9701 to 50.8402, 28.9650 to 50.8300, -33.5 to -70.25)
        val back = Polyline.decode6(encode6(pts))
        assertEquals(pts.size, back.size)
        pts.zip(back).forEach { (e, a) -> assertEquals(e.first, a.latitude, 1e-6); assertEquals(e.second, a.longitude, 1e-6) }
    }
    @Test fun polylineEmptyAndTruncated() {
        assertTrue(Polyline.decode6("").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { Polyline.decode6("_") }
    }

    @Test fun maneuverCodes() {
        assertEquals(ManeuverType.START, ManeuverType.fromValhalla(1))
        assertEquals(ManeuverType.DESTINATION, ManeuverType.fromValhalla(4))
        assertEquals(ManeuverType.RIGHT, ManeuverType.fromValhalla(10))
        assertEquals(ManeuverType.LEFT, ManeuverType.fromValhalla(15))
        assertEquals(ManeuverType.ROUNDABOUT_ENTER, ManeuverType.fromValhalla(26))
        assertEquals(ManeuverType.ROUNDABOUT_EXIT, ManeuverType.fromValhalla(27))
        assertEquals(ManeuverType.MERGE, ManeuverType.fromValhalla(37))
        assertEquals(ManeuverType.UNKNOWN, ManeuverType.fromValhalla(999))
        assertTrue(ManeuverType.SHARP_LEFT.isTurnLeft); assertTrue(ManeuverType.SLIGHT_RIGHT.isTurnRight)
        assertTrue(ManeuverType.U_TURN_LEFT.isUTurn); assertTrue(ManeuverType.DESTINATION_LEFT.isDestination)
        assertFalse(ManeuverType.LEFT.isTurnRight)
    }

    private val sampleJson = """{"trip":{"summary":{"length":1.234,"time":95.0},"legs":[{"shape":"${encode6(listOf(28.97 to 50.83, 28.98 to 50.84))}",
      "maneuvers":[{"type":1,"instruction":"Drive","street_names":["بلوار آزادی"],"begin_shape_index":0,"end_shape_index":1,"length":0.6,"time":40.0},
      {"type":26,"instruction":"Enter","roundabout_exit_count":2,"begin_shape_index":1,"end_shape_index":1,"length":0.1,"time":5.0},
      {"type":4,"instruction":"Arrive","begin_shape_index":1,"end_shape_index":1,"length":0.0,"time":0.0}]}]}}"""

    @Test fun parsesRoute() {
        val r = ValhallaRouteParser.parse(sampleJson, "valhalla-test")
        assertEquals(1234.0, r.distanceMeters, 1e-6); assertEquals(95.0, r.durationSeconds, 1e-9)
        assertEquals(2, r.shape.size); assertEquals(3, r.maneuvers.size)
        assertEquals(listOf("بلوار آزادی"), r.maneuvers[0].streetNames)
        assertEquals(600.0, r.maneuvers[0].lengthMeters, 1e-6)
        assertEquals(2, r.maneuvers[1].roundaboutExit); assertNull(r.maneuvers[0].roundaboutExit)
        assertTrue(r.maneuvers[2].type.isDestination); assertTrue(r.maneuvers[2].streetNames.isEmpty())
        assertEquals("valhalla-test", r.engineName)
    }
    @Test fun parseGarbageThrowsParseException() {
        assertThrows(ValhallaRouteParser.ParseException::class.java) { ValhallaRouteParser.parse("not json", "x") }
        assertThrows(ValhallaRouteParser.ParseException::class.java) { ValhallaRouteParser.parse("""{"trip":{}}""", "x") }
    }

    @Test fun errorMapping() {
        assertEquals(RouteFailureKind.NO_ROAD_NEAR, ValhallaRouteParser.mapError("ValhallaError(code=171, No suitable edges near location)").kind)
        assertEquals(RouteFailureKind.NO_ROAD_NEAR, ValhallaRouteParser.mapError("ValhallaError(code=170, x)").kind)
        assertEquals(RouteFailureKind.NO_ROUTE, ValhallaRouteParser.mapError("ValhallaError(code=442, No path could be found for input)").kind)
        assertEquals(RouteFailureKind.INVALID_INPUT, ValhallaRouteParser.mapError("ValhallaError(code=120, bad)").kind)
        assertEquals(RouteFailureKind.ENGINE_ERROR, ValhallaRouteParser.mapError("boom").kind)
        assertEquals(RouteFailureKind.ENGINE_ERROR, ValhallaRouteParser.mapError(null).kind)
    }

    @Test fun pointValidity() {
        assertTrue(RoutePoint(28.97, 50.83).isValid)
        assertFalse(RoutePoint(91.0, 0.0).isValid); assertFalse(RoutePoint(0.0, 181.0).isValid); assertFalse(RoutePoint(Double.NaN, 0.0).isValid)
    }

    @Test fun formatting() {
        assertEquals("۱۲۳", RouteFormat.digits("123"))
        assertEquals("۵۰ متر", RouteFormat.distance(50.0)); assertEquals("۳۵۰ متر", RouteFormat.distance(347.0))
        assertEquals("۱٫۲ کیلومتر", RouteFormat.distance(1234.0)); assertEquals("۱۲۰ کیلومتر", RouteFormat.distance(120_400.0))
        assertEquals("کمتر از ۱ دقیقه", RouteFormat.duration(30.0)); assertEquals("۵ دقیقه", RouteFormat.duration(300.0))
        assertEquals("۱ ساعت", RouteFormat.duration(3600.0)); assertEquals("۱ ساعت و ۱۵ دقیقه", RouteFormat.duration(4500.0))
    }

    private fun m(t: ManeuverType, names: List<String> = emptyList(), exit: Int? = null) = Maneuver(t, 0, names, exit, 0, 0, 0.0, 0.0, "")
    @Test fun maneuverText() {
        assertEquals("به راست بپیچید و در «ولیعصر» ادامه دهید", RouteFormat.maneuver(m(ManeuverType.RIGHT, listOf("ولیعصر"))))
        assertEquals("به چپ بپیچید", RouteFormat.maneuver(m(ManeuverType.LEFT)))
        assertEquals("وارد میدان شوید و از خروجی دوم خارج شوید", RouteFormat.maneuver(m(ManeuverType.ROUNDABOUT_ENTER, exit = 2)))
        assertEquals("به مقصد رسیدید", RouteFormat.maneuver(m(ManeuverType.DESTINATION)))
        assertEquals("دوربرگردان کنید", RouteFormat.maneuver(m(ManeuverType.U_TURN_LEFT)))
    }

    @Test fun failureTexts() {
        RouteFailureKind.values().forEach { assertTrue(RouteFormat.failure(RouteFailure(it, "")).isNotBlank()) }
    }
}
