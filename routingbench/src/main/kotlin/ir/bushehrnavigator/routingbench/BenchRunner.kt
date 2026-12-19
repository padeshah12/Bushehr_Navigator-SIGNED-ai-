package ir.bushehrnavigator.routingbench

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Runs the whole R1 measurement and returns it as JSON. Nothing here is a pass/fail verdict; the CI script judges. */
class BenchRunner(private val ctx: Context, private val engine: EngineBridge, private val say: (String) -> Unit) {

    private fun procKb(key: String): Long = try {
        File("/proc/self/status").readLines().first { it.startsWith("$key:") }.split(Regex("\\s+"))[1].toLong()
    } catch (e: Exception) { -1 }

    private fun mem(): JSONObject {
        val mi = Debug.MemoryInfo(); Debug.getMemoryInfo(mi)
        return JSONObject().put("vmHwmKb", procKb("VmHWM")).put("vmRssKb", procKb("VmRSS"))
            .put("pssKb", mi.totalPss).put("nativeHeapAllocKb", Debug.getNativeHeapAllocatedSize() / 1024)
    }

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1_000_000.0

    private fun summarize(raw: String): JSONObject {
        val trip = JSONObject(raw).getJSONObject("trip")
        val sum = trip.getJSONObject("summary")
        val leg = trip.getJSONArray("legs").getJSONObject(0)
        val man = leg.getJSONArray("maneuvers")
        val ms = JSONArray()
        for (i in 0 until man.length()) {
            val m = man.getJSONObject(i)
            ms.put(JSONObject().put("type", m.optInt("type")).put("instruction", m.optString("instruction"))
                .put("verbal_pre", m.optString("verbal_pre_transition_instruction"))
                .put("verbal_post", m.optString("verbal_post_transition_instruction"))
                .put("street_names", m.optJSONArray("street_names") ?: JSONArray())
                .put("begin_street_names", m.optJSONArray("begin_street_names") ?: JSONArray())
                .put("begin_idx", m.optInt("begin_shape_index")).put("end_idx", m.optInt("end_shape_index"))
                .put("length_km", m.optDouble("length")).put("time_s", m.optDouble("time"))
                .put("roundabout_exit_count", m.optInt("roundabout_exit_count", -1)))
        }
        return JSONObject().put("length_km", sum.getDouble("length")).put("time_s", sum.getDouble("time"))
            .put("language", trip.optString("language")).put("shape", leg.getString("shape")).put("maneuvers", ms)
    }

    private fun timedRoute(req: String, repeats: Int): Pair<JSONObject, List<Double>> {
        var last: JSONObject? = null
        val times = ArrayList<Double>()
        repeat(repeats) { val t0 = System.nanoTime(); val raw = engine.routeRaw(req); times.add(ms(t0)); if (last == null) last = summarize(raw) }
        return last!! to times
    }

    fun run(): JSONObject {
        val res = JSONObject()
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
        res.put("engine", engine.name).put("engine_available", engine.available)
        res.put("device", JSONObject().put("model", Build.MODEL).put("manufacturer", Build.MANUFACTURER).put("sdk", Build.VERSION.SDK_INT)
            .put("supported_abis", JSONArray(Build.SUPPORTED_ABIS.toList())).put("total_ram_mb", mi.totalMem / 1048576)
            .put("memory_class_mb", am.memoryClass).put("cores", Runtime.getRuntime().availableProcessors()))
        res.put("mem_start", mem()); say("device: ${Build.MODEL} abis=${Build.SUPPORTED_ABIS.joinToString()}")
        if (!engine.available) { res.put("note", "baseline flavor: no engine, memory baseline only"); return res }

        val dir = File(ctx.filesDir, "graph").apply { mkdirs() }
        val tar = File(dir, "tiles.tar")
        val t0 = System.nanoTime()
        ctx.assets.open("graph/tiles.tar").use { i -> tar.outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
        res.put("graph_copy_ms", ms(t0)).put("graph_bytes", tar.length())
        val cfg = ctx.assets.open("graph/valhalla-device-template.json").bufferedReader().readText()
            .replace("@TILES_TAR@", tar.absolutePath).replace("@TILES_DIR@", File(dir, "tiles").apply { mkdirs() }.absolutePath)
        val cfgFile = File(dir, "valhalla.json").apply { writeText(cfg) }
        res.put("mem_after_copy", mem())

        val t1 = System.nanoTime()
        try { engine.open(cfgFile.absolutePath) } catch (e: Throwable) {
            res.put("open_error", e.toString()); say("OPEN FAILED: $e"); return res
        }
        res.put("engine_init_ms", ms(t1)); res.put("mem_after_init", mem()); say("engine opened in ${"%.0f".format(ms(t1))} ms")

        val routes = JSONObject(ctx.assets.open("graph/routes.json").bufferedReader().readText()).getJSONArray("routes")
        val out = JSONArray()
        for (k in 0 until routes.length()) {
            val r = routes.getJSONObject(k); val o = JSONObject().put("id", r.getString("id")).put("kind", r.getString("kind"))
            try {
                val (s, times) = timedRoute(r.getJSONObject("request").toString(), 4)   // 1 cold + 3 warm
                o.put("ok", true).put("first_ms", times[0]).put("warm_ms", JSONArray(times.drop(1))).put("route", s)
                say("${r.getString("id")}: ${"%.2f".format(s.getDouble("length_km"))} km, ${s.getJSONArray("maneuvers").length()} maneuvers, ${"%.0f".format(times[0])} ms")
                // reroute: start from a shape point at 50% (pretend the driver is there) toward the same destination
                if (r.getString("language") == "en-US" && r.getString("kind") != "uturn-probe") {
                    val shape = Polyline6.decode(s.getString("shape")); val mid = shape[shape.size / 2]
                    val req = JSONObject(r.getJSONObject("request").toString())
                    req.getJSONArray("locations").put(0, JSONObject().put("lat", mid[1]).put("lon", mid[0]))
                    val (rs, rt) = timedRoute(req.toString(), 3)
                    o.put("reroute_ms", JSONArray(rt)).put("reroute_length_km", rs.getDouble("length_km"))
                }
            } catch (e: Throwable) { o.put("ok", false).put("error", e.toString()); say("${r.getString("id")}: ERROR $e") }
            out.put(o)
        }
        res.put("routes", out).put("mem_end", mem())
        engine.close()
        return res
    }
}
