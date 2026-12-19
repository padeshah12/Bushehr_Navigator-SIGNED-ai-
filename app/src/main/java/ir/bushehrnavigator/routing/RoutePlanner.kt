package ir.bushehrnavigator.routing

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ir.bushehrnavigator.map.pack.InstalledPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

data class RouteEndpoint(val label: String, val point: RoutePoint)

enum class PickMode { ORIGIN, DESTINATION }

sealed interface RouteUiState {
    data object Idle : RouteUiState
    data object Computing : RouteUiState
    data class Ready(val route: RouteResult, val elapsedMs: Double) : RouteUiState
    data class Failed(val failure: RouteFailure) : RouteUiState
}

/**
 * Compose-facing owner of the route: the chosen origin and destination, the engine and the result.
 * The engine is opened lazily from the installed package's routing graph and closed with [close].
 * Everything runs on the device; there is no network code here.
 */
@Stable
class RoutePlanner(private val context: Context) {
    var origin by mutableStateOf<RouteEndpoint?>(null)
        private set
    var destination by mutableStateOf<RouteEndpoint?>(null)
        private set
    var pickMode by mutableStateOf(PickMode.DESTINATION)
    var state by mutableStateOf<RouteUiState>(RouteUiState.Idle)
        private set

    private var engine: RoutingEngine? = null
    private var engineGraphSha: String? = null

    val active: Boolean get() = origin != null || destination != null

    fun setOrigin(label: String, point: RoutePoint) { origin = RouteEndpoint(label, point) }
    fun setDestination(label: String, point: RoutePoint) { destination = RouteEndpoint(label, point) }

    /** Fills the slot chosen by [pickMode] (used by a long press on the map). */
    fun setPicked(label: String, point: RoutePoint) {
        if (pickMode == PickMode.ORIGIN) setOrigin(label, point) else setDestination(label, point)
    }

    fun swap() { val o = origin; origin = destination; destination = o }

    fun clear() {
        origin = null
        destination = null
        state = RouteUiState.Idle
    }

    /** Recomputes the route for the current endpoints against the installed package. Safe to call again on any change. */
    suspend fun compute(pkg: InstalledPackage?) {
        val from = origin
        val to = destination
        if (from == null || to == null) {
            state = RouteUiState.Idle
            return
        }
        if (!from.point.isValid || !to.point.isValid) {
            state = RouteUiState.Failed(RouteFailure(RouteFailureKind.INVALID_INPUT, "coordinates out of range"))
            return
        }
        if (distanceMeters(from.point, to.point) < 10.0) {
            state = RouteUiState.Failed(RouteFailure(RouteFailureKind.INVALID_INPUT, "origin equals destination"))
            return
        }
        val graph = RoutingGraph.statusOf(pkg)
        if (graph is RoutingGraphStatus.Unavailable) {
            state = RouteUiState.Failed(RouteFailure(RouteFailureKind.NO_GRAPH, graph.reason))
            return
        }
        graph as RoutingGraphStatus.Available
        state = RouteUiState.Computing
        try {
            val started = System.nanoTime()
            val outcome = withContext(Dispatchers.IO) {
                val opened = engineFor(pkg!!, graph)
                opened.route(RouteRequest(from.point, to.point))
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000.0
            state = when (outcome) {
                is RouteOutcome.Success -> RouteUiState.Ready(outcome.route, elapsed)
                is RouteOutcome.Failure -> RouteUiState.Failed(outcome.failure)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) { // includes UnsatisfiedLinkError if the native library cannot load
            state = RouteUiState.Failed(RouteFailure(RouteFailureKind.ENGINE_ERROR, e.toString()))
        }
    }

    /** Debug/benchmark access to the same engine instance the UI uses. */
    suspend fun engineForBatch(pkg: InstalledPackage): RoutingEngine? {
        val graph = RoutingGraph.statusOf(pkg) as? RoutingGraphStatus.Available ?: return null
        return withContext(Dispatchers.IO) { engineFor(pkg, graph) }
    }

    @Synchronized
    private fun engineFor(pkg: InstalledPackage, graph: RoutingGraphStatus.Available): RoutingEngine {
        val sha = pkg.manifest.layers.routingGraph.sha256
        val current = engine
        if (current != null && engineGraphSha == sha) return current
        current?.close()
        val opened = ValhallaRoutingEngine.open(context, graph.file)
        engine = opened
        engineGraphSha = sha
        return opened
    }

    fun close() {
        engine?.close()
        engine = null
        engineGraphSha = null
    }

    private fun distanceMeters(a: RoutePoint, b: RoutePoint): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(a.latitude)) * Math.cos(Math.toRadians(b.latitude)) * Math.sin(dLon / 2).let { it * it }
        return 2 * 6_371_000.0 * Math.asin(Math.sqrt(h))
    }
}
