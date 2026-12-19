package ir.bushehrnavigator.routing.debug

import android.content.Context
import android.util.Log
import ir.bushehrnavigator.map.pack.InstalledPackage
import ir.bushehrnavigator.routing.RouteOutcome
import ir.bushehrnavigator.routing.RoutePlanner
import ir.bushehrnavigator.routing.RoutePoint
import ir.bushehrnavigator.routing.RouteRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * DEBUG ONLY (the caller checks FLAG_DEBUGGABLE). Runs the routes listed in `files/route-batch.json` through the same engine
 * instance the UI uses and writes `files/route-batch-results.json` in the format `scripts/routing/verify_routes.py` reads.
 * Used by the CI emulator test; it is not part of the product behaviour.
 */
object RouteBatchRunner {
    private const val TAG = "ROUTE_BATCH"

    private fun procKb(key: String): Long = try {
        File("/proc/self/status").readLines().first { it.startsWith("$key:") }.split(Regex("\\s+"))[1].toLong()
    } catch (e: Exception) { -1 }

    private fun mem() = JSONObject().put("vmHwmKb", procKb("VmHWM")).put("vmRssKb", procKb("VmRSS"))

    suspend fun run(context: Context, planner: RoutePlanner, pkg: InstalledPackage) {
        val input = File(context.filesDir, "route-batch.json")
        if (!input.isFile) { Log.e(TAG, "BATCH_ERROR no route-batch.json"); return }
        val spec = JSONObject(input.readText())
        val items = spec.getJSONArray("routes")
        val result = JSONObject().put("mem_start", mem())
        val t0 = System.nanoTime()
        val engine = planner.engineForBatch(pkg)
        if (engine == null) { result.put("open_error", "no engine (graph missing or incompatible)") ; finish(context, result); return }
        result.put("engine", engine.name).put("engine_init_ms", (System.nanoTime() - t0) / 1e6).put("mem_after_init", mem())

        val out = JSONArray()
        for (i in 0 until items.length()) {
            val r = items.getJSONObject(i)
            val from = r.getJSONArray("from_ll"); val to = r.getJSONArray("to_ll")
            val request = RouteRequest(RoutePoint(from.getDouble(1), from.getDouble(0)), RoutePoint(to.getDouble(1), to.getDouble(0)),
                if (r.has("heading")) r.getDouble("heading") else null)
            val o = JSONObject().put("id", r.getString("id")).put("kind", r.optString("kind", "batch")).put("expect", r.optString("expect", "route"))
            val times = ArrayList<Double>()
            var last: RouteOutcome? = null
            repeat(3) { val s = System.nanoTime(); last = engine.route(request); times.add((System.nanoTime() - s) / 1e6) }
            when (val outcome = last!!) {
                is RouteOutcome.Success -> {
                    val route = outcome.route
                    o.put("ok", true).put("first_ms", times[0]).put("warm_ms", JSONArray(times.drop(1)))
                    o.put("route", JSONObject().put("length_km", route.distanceMeters / 1000.0).put("time_s", route.durationSeconds)
                        .put("language", "en-US").put("shape", route.encodedShape)
                        .put("maneuvers", JSONArray().also { arr ->
                            route.maneuvers.forEach { m ->
                                arr.put(JSONObject().put("type", m.rawType).put("instruction", m.engineInstruction)
                                    .put("street_names", JSONArray(m.streetNames)).put("begin_idx", m.beginShapeIndex)
                                    .put("length_km", m.lengthMeters / 1000.0).put("roundabout_exit_count", m.roundaboutExit ?: -1))
                            }
                        }))
                }
                is RouteOutcome.Failure -> o.put("ok", false).put("first_ms", times[0]).put("failure_kind", outcome.failure.kind.name).put("error", outcome.failure.detail)
            }
            out.put(o)
        }
        result.put("routes", out).put("mem_after_routes", mem())

        // stability: many more requests on the same engine instance
        val stress = spec.optJSONObject("stress")
        if (stress != null && items.length() > 0) {
            val n = stress.getInt("repeat")
            var ok = 0; var failed = 0; var slowest = 0.0; val all = ArrayList<Double>()
            for (k in 0 until n) {
                val r = items.getJSONObject(k % items.length())
                if (r.optString("expect", "route") != "route") continue
                val from = r.getJSONArray("from_ll"); val to = r.getJSONArray("to_ll")
                val s = System.nanoTime()
                val outcome = engine.route(RouteRequest(RoutePoint(from.getDouble(1), from.getDouble(0)), RoutePoint(to.getDouble(1), to.getDouble(0))))
                val ms = (System.nanoTime() - s) / 1e6
                all.add(ms); if (ms > slowest) slowest = ms
                if (outcome is RouteOutcome.Success) ok++ else failed++
            }
            all.sort()
            result.put("stress", JSONObject().put("requests", all.size).put("ok", ok).put("failed", failed).put("slowest_ms", slowest)
                .put("median_ms", if (all.isEmpty()) 0.0 else all[all.size / 2]).put("p95_ms", if (all.isEmpty()) 0.0 else all[minOf(all.size - 1, (all.size * 0.95).toInt())]))
        }
        result.put("mem_end", mem())
        finish(context, result)
    }

    private fun finish(context: Context, result: JSONObject) {
        val json = result.toString()
        File(context.filesDir, "route-batch-results.json").writeText(json)
        Log.i(TAG, "BATCH_DONE bytes=${json.length}")
    }
}
