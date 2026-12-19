package ir.bushehrnavigator.routing

import org.json.JSONObject

/** Pure parsing of Valhalla's route JSON and error text. No native code, so it is covered by JVM unit tests. */
object ValhallaRouteParser {

    class ParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun parse(rawJson: String, engineName: String): RouteResult {
        try {
            val trip = JSONObject(rawJson).getJSONObject("trip")
            val summary = trip.getJSONObject("summary")
            val leg = trip.getJSONArray("legs").getJSONObject(0)
            val encoded = leg.getString("shape")
            val shape = Polyline.decode6(encoded)
            val raw = leg.getJSONArray("maneuvers")
            val maneuvers = List(raw.length()) { index ->
                val m = raw.getJSONObject(index)
                val names = m.optJSONArray("street_names")
                val code = m.optInt("type", 0)
                val type = ManeuverType.fromValhalla(code)
                Maneuver(
                    type = type,
                    rawType = code,
                    streetNames = if (names == null) emptyList() else List(names.length()) { names.getString(it) },
                    roundaboutExit = if (type == ManeuverType.ROUNDABOUT_ENTER && m.has("roundabout_exit_count")) m.getInt("roundabout_exit_count") else null,
                    beginShapeIndex = m.optInt("begin_shape_index"),
                    endShapeIndex = m.optInt("end_shape_index"),
                    lengthMeters = m.optDouble("length", 0.0) * 1000.0,
                    durationSeconds = m.optDouble("time", 0.0),
                    engineInstruction = m.optString("instruction")
                )
            }
            return RouteResult(
                distanceMeters = summary.getDouble("length") * 1000.0,
                durationSeconds = summary.getDouble("time"),
                shape = shape,
                encodedShape = encoded,
                maneuvers = maneuvers,
                engineName = engineName
            )
        } catch (e: org.json.JSONException) {
            throw ParseException("unreadable route response: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw ParseException("unreadable route shape: ${e.message}", e)
        }
    }

    private val CODE = Regex("code=(\\d+)")

    /**
     * Maps the engine's error text (`ValhallaError(code=171, No suitable edges near location)`) to a failure kind.
     * Valhalla codes: 170-171 no road near a location, 442-443 no path found, other 4xx invalid request.
     */
    fun mapError(message: String?): RouteFailure {
        val text = message.orEmpty()
        val code = CODE.find(text)?.groupValues?.get(1)?.toIntOrNull()
        val kind = when {
            code == 170 || code == 171 || text.contains("No suitable edges", ignoreCase = true) -> RouteFailureKind.NO_ROAD_NEAR
            code == 442 || code == 443 || text.contains("No path could be found", ignoreCase = true) -> RouteFailureKind.NO_ROUTE
            code != null && code in 100..499 -> RouteFailureKind.INVALID_INPUT
            else -> RouteFailureKind.ENGINE_ERROR
        }
        return RouteFailure(kind, text)
    }
}
