package ir.bushehrnavigator.routing

/**
 * Engine-independent routing types. Nothing in this file mentions Valhalla: the UI, the guidance code and a future
 * voice layer depend on these types only, so the engine can be replaced behind [RoutingEngine].
 */
data class RoutePoint(val latitude: Double, val longitude: Double) {
    val isValid: Boolean get() = latitude in -90.0..90.0 && longitude in -180.0..180.0 && !latitude.isNaN() && !longitude.isNaN()
}

data class RouteRequest(
    val origin: RoutePoint,
    val destination: RoutePoint,
    /** Compass heading of the vehicle at the origin, when known (live GPS later). */
    val originHeading: Double? = null
)

/** Maneuver kinds, mapped from the engine's numeric codes. Voice/guidance code uses this enum, never the raw code. */
enum class ManeuverType {
    START, START_RIGHT, START_LEFT,
    DESTINATION, DESTINATION_RIGHT, DESTINATION_LEFT,
    BECOMES, CONTINUE,
    SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, U_TURN_RIGHT, U_TURN_LEFT, SHARP_LEFT, LEFT, SLIGHT_LEFT,
    RAMP_STRAIGHT, RAMP_RIGHT, RAMP_LEFT, EXIT_RIGHT, EXIT_LEFT,
    STAY_STRAIGHT, STAY_RIGHT, STAY_LEFT, MERGE,
    ROUNDABOUT_ENTER, ROUNDABOUT_EXIT, FERRY_ENTER, FERRY_EXIT,
    UNKNOWN;

    val isTurnRight: Boolean get() = this == SLIGHT_RIGHT || this == RIGHT || this == SHARP_RIGHT
    val isTurnLeft: Boolean get() = this == SLIGHT_LEFT || this == LEFT || this == SHARP_LEFT
    val isUTurn: Boolean get() = this == U_TURN_LEFT || this == U_TURN_RIGHT
    val isDestination: Boolean get() = this == DESTINATION || this == DESTINATION_LEFT || this == DESTINATION_RIGHT

    companion object {
        /** Valhalla `trip.legs[].maneuvers[].type` codes (see the Valhalla turn-by-turn API reference). */
        fun fromValhalla(code: Int): ManeuverType = when (code) {
            1 -> START; 2 -> START_RIGHT; 3 -> START_LEFT
            4 -> DESTINATION; 5 -> DESTINATION_RIGHT; 6 -> DESTINATION_LEFT
            7 -> BECOMES; 8 -> CONTINUE
            9 -> SLIGHT_RIGHT; 10 -> RIGHT; 11 -> SHARP_RIGHT; 12 -> U_TURN_RIGHT; 13 -> U_TURN_LEFT
            14 -> SHARP_LEFT; 15 -> LEFT; 16 -> SLIGHT_LEFT
            17 -> RAMP_STRAIGHT; 18 -> RAMP_RIGHT; 19 -> RAMP_LEFT; 20 -> EXIT_RIGHT; 21 -> EXIT_LEFT
            22 -> STAY_STRAIGHT; 23 -> STAY_RIGHT; 24 -> STAY_LEFT
            25, 37, 38 -> MERGE
            26 -> ROUNDABOUT_ENTER; 27 -> ROUNDABOUT_EXIT; 28 -> FERRY_ENTER; 29 -> FERRY_EXIT
            else -> UNKNOWN
        }
    }
}

/**
 * One step of the route, kept structured so a Persian voice layer can build its own sentence later.
 * [streetNames] holds only names that exist in the map data (empty when OSM has no name).
 */
data class Maneuver(
    val type: ManeuverType,
    val rawType: Int,
    val streetNames: List<String>,
    /** 1-based exit number for ROUNDABOUT_ENTER, null otherwise. */
    val roundaboutExit: Int?,
    val beginShapeIndex: Int,
    val endShapeIndex: Int,
    val lengthMeters: Double,
    val durationSeconds: Double,
    /** The engine's own (English) sentence. Kept for diagnostics only; the app does not show or speak it. */
    val engineInstruction: String
)

data class RouteResult(
    val distanceMeters: Double,
    val durationSeconds: Double,
    val shape: List<RoutePoint>,
    /** The same shape as the engine returned it (polyline, 6 digits), kept for debug dumps and verification. */
    val encodedShape: String,
    val maneuvers: List<Maneuver>,
    val engineName: String
)

enum class RouteFailureKind {
    /** The package has no routing graph, or its graph does not match this engine. */
    NO_GRAPH,
    INVALID_INPUT,
    /** No road close enough to the origin or destination (outside the graph, in the sea, in the desert). */
    NO_ROAD_NEAR,
    /** Both points are on the network but the engine found no connection. */
    NO_ROUTE,
    ENGINE_ERROR
}

data class RouteFailure(val kind: RouteFailureKind, val detail: String)

sealed interface RouteOutcome {
    data class Success(val route: RouteResult) : RouteOutcome
    data class Failure(val failure: RouteFailure) : RouteOutcome
}

interface RoutingEngine : java.io.Closeable {
    val name: String
    suspend fun route(request: RouteRequest): RouteOutcome
}
