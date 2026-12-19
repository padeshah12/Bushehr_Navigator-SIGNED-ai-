package ir.bushehrnavigator.routing

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.ValhallaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The only class that imports `com.valhalla.*`. It opens a Valhalla actor on a local tile extract (`tiles.tar`) and never
 * configures a tile URL, so routing cannot reach the network (the engine only fetches tiles through HTTP when `tile_url` is set).
 */
class ValhallaRoutingEngine private constructor(private val valhalla: Valhalla) : RoutingEngine {

    override val name: String = "valhalla-$GRAPH_VERSION (ai.mapmap)"

    override suspend fun route(request: RouteRequest): RouteOutcome {
        if (!request.origin.isValid || !request.destination.isValid) {
            return RouteOutcome.Failure(RouteFailure(RouteFailureKind.INVALID_INPUT, "coordinates out of range"))
        }
        return withContext(Dispatchers.Default) {
            try {
                RouteOutcome.Success(ValhallaRouteParser.parse(valhalla.routeRaw(buildRequestJson(request)), name))
            } catch (e: ValhallaException) {
                RouteOutcome.Failure(ValhallaRouteParser.mapError(e.message))
            } catch (e: ValhallaRouteParser.ParseException) {
                RouteOutcome.Failure(RouteFailure(RouteFailureKind.ENGINE_ERROR, e.message.orEmpty()))
            } catch (e: IllegalStateException) { // closed actor
                RouteOutcome.Failure(RouteFailure(RouteFailureKind.ENGINE_ERROR, e.message.orEmpty()))
            }
        }
    }

    override fun close() = valhalla.close()

    companion object {
        /** The Valhalla version the graph tiles must have been built with (recorded in the package manifest). */
        const val GRAPH_VERSION = "3.9.1"
        private const val TEMPLATE_ASSET = "routing/valhalla-template.json"

        internal fun buildRequestJson(request: RouteRequest): String {
            fun location(p: RoutePoint, heading: Double?) = JSONObject().put("lat", p.latitude).put("lon", p.longitude).apply {
                if (heading != null) put("heading", heading)
            }
            return JSONObject()
                .put("locations", JSONArray().put(location(request.origin, request.originHeading)).put(location(request.destination, null)))
                .put("costing", "auto")
                // The engine narrates in English only (R1 evidence); the app builds Persian text itself from the structured fields.
                .put("directions_options", JSONObject().put("units", "kilometers").put("language", "en-US"))
                .toString()
        }

        /** Opens the engine on [graphTar]. Runs blocking disk and native work: call from a background thread. */
        fun open(context: Context, graphTar: File): ValhallaRoutingEngine {
            require(graphTar.isFile) { "routing graph missing: ${graphTar.path}" }
            val dir = File(context.filesDir, "routing").apply { mkdirs() }
            val config = context.assets.open(TEMPLATE_ASSET).bufferedReader().use { it.readText() }
                .replace("@TILES_TAR@", graphTar.absolutePath)
                .replace("@TILES_DIR@", File(dir, "unused-tile-dir").absolutePath)
            check(!config.contains("tile_url")) { "a tile_url would allow network access; refusing" }
            val configFile = File(dir, "valhalla.json").apply { writeText(config) }
            return ValhallaRoutingEngine(Valhalla(configFile.absolutePath))
        }
    }
}
