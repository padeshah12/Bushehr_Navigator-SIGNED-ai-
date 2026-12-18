package ir.bushehrnavigator.routingbench

/** Valhalla encodes route shapes as polyline with 6 digits of precision. Returns [lon, lat] pairs. */
object Polyline6 {
    fun decode(s: String): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        var i = 0; var lat = 0; var lon = 0
        while (i < s.length) {
            for (axis in 0..1) {
                var shift = 0; var result = 0; var b: Int
                do { b = s[i++].code - 63; result = result or ((b and 0x1f) shl shift); shift += 5 } while (b >= 0x20)
                val d = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
                if (axis == 0) lat += d else lon += d
            }
            out.add(doubleArrayOf(lon / 1e6, lat / 1e6))
        }
        return out
    }
}
