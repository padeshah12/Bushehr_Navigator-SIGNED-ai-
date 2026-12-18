package ir.bushehrnavigator.routingbench

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    companion object { @Volatile private var started = false }   // the first CI run showed the activity being recreated: two bench threads ran at once
    private lateinit var tv: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tv = TextView(this).apply { textSize = 12f; setPadding(24, 24, 24, 24); text = "Routing R1 bench\n" }
        setContentView(ScrollView(this).apply { addView(tv) })
        if (started) { tv.append("bench already running in this process\n"); return }
        started = true
        thread(name = "bench") {
            val line = { s: String -> Log.i("BENCH", s); runOnUiThread { tv.append(s + "\n") } }
            try {
                val json = BenchRunner(this, EngineFactory.create(), line).run().toString()
                File(filesDir, "results.json").writeText(json)
                json.chunked(3000).forEachIndexed { i, c -> Log.i("BENCH_JSON", "$i:$c") }
                line("BENCH_DONE bytes=${json.length}")
            } catch (e: Throwable) { Log.e("BENCH", "crash", e); line("BENCH_CRASH $e") }
        }
    }
}
