package ir.bushehrnavigator.routing

/**
 * Contracts for live navigation. **Only interfaces and data types: nothing here is implemented or tested.**
 * They exist so the GPS pipeline, off-route detection and re-routing can be added later behind the same [RoutingEngine]
 * without changing the UI or the engine wrapper. Until each one has its own independent, successful test it must not be
 * described as a feature of the app.
 */
data class LocationFix(
    val point: RoutePoint,
    val accuracyMeters: Float?,
    val bearingDegrees: Float?,
    val speedMetersPerSecond: Float?,
    val timeMillis: Long
)

/** A source of device positions (the platform location manager later; a scripted source in tests). */
interface LocationSource {
    fun start(onFix: (LocationFix) -> Unit)
    fun stop()
}

/** Where the vehicle is relative to the planned route. */
sealed interface NavigationProgress {
    data class OnRoute(val nextManeuverIndex: Int, val metersToNextManeuver: Double, val metersRemaining: Double) : NavigationProgress
    data object OffRoute : NavigationProgress
    data object Arrived : NavigationProgress
}

interface RouteTracker {
    fun update(route: RouteResult, fix: LocationFix): NavigationProgress
}

/** Decides when a fix means "left the route" (threshold and persistence are policy to be tested on real drives). */
interface OffRouteDetector {
    fun isOffRoute(route: RouteResult, fix: LocationFix): Boolean
}
