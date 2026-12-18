package ir.bushehrnavigator.routingbench

/** The only surface the benchmark needs from an engine; the app would put its own RoutingEngine interface here. */
interface EngineBridge {
    val name: String
    val available: Boolean
    fun open(configPath: String)
    fun routeRaw(requestJson: String): String
    fun close()
}
