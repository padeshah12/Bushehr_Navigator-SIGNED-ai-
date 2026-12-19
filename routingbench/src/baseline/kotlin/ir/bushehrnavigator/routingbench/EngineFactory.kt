package ir.bushehrnavigator.routingbench

/** Baseline flavor: no routing engine on the classpath. Used to measure what the engine adds to APK size and RAM. */
object EngineFactory {
    fun create(): EngineBridge = object : EngineBridge {
        override val name = "baseline-no-engine"
        override val available = false
        override fun open(configPath: String) = throw IllegalStateException("no engine in the baseline flavor")
        override fun routeRaw(requestJson: String): String = throw IllegalStateException("no engine in the baseline flavor")
        override fun close() {}
    }
}
