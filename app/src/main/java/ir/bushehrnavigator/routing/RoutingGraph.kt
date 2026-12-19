package ir.bushehrnavigator.routing

import ir.bushehrnavigator.map.pack.InstalledPackage
import java.io.File

/** What the installed package offers for routing, decided from the manifest alone (no native code). */
sealed interface RoutingGraphStatus {
    data class Available(val file: File, val sizeBytes: Long) : RoutingGraphStatus
    data class Unavailable(val reason: String) : RoutingGraphStatus
}

object RoutingGraph {
    fun statusOf(pkg: InstalledPackage?, expectedEngineVersion: String = ValhallaRoutingEngine.GRAPH_VERSION): RoutingGraphStatus {
        if (pkg == null) return RoutingGraphStatus.Unavailable("بستهٔ نقشه نصب نشده است.")
        val layer = pkg.manifest.layers.routingGraph
        if (!layer.included || layer.file == null) return RoutingGraphStatus.Unavailable("بستهٔ نقشه گراف مسیریابی ندارد.")
        if (layer.engineVersion != expectedEngineVersion) {
            return RoutingGraphStatus.Unavailable("گراف مسیریابی با این موتور سازگار نیست (نسخهٔ گراف ${layer.engineVersion ?: "نامشخص"}، موتور $expectedEngineVersion).")
        }
        val file = File(pkg.directory, layer.file)
        return if (file.isFile) RoutingGraphStatus.Available(file, file.length())
        else RoutingGraphStatus.Unavailable("فایل گراف مسیریابی پیدا نشد.")
    }
}
