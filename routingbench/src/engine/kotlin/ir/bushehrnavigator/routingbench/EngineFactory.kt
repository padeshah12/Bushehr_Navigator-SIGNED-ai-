package ir.bushehrnavigator.routingbench

import com.valhalla.valhalla.Valhalla

/** Shared by the mapmap and rallista flavors: both publish the same Kotlin API (com.valhalla.valhalla.Valhalla). */
object EngineFactory {
    fun create(): EngineBridge = object : EngineBridge {
        private var valhalla: Valhalla? = null
        override val name = BuildConfig.FLAVOR
        override val available = true
        override fun open(configPath: String) { valhalla = Valhalla(configPath) }
        override fun routeRaw(requestJson: String): String = valhalla!!.routeRaw(requestJson)
        override fun close() { valhalla?.close(); valhalla = null }
    }
}
