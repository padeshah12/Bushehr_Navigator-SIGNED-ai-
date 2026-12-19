package ir.bushehrnavigator.routing

/** Valhalla shapes are polylines with 6 decimal digits of precision. */
object Polyline {
    fun decode6(encoded: String): List<RoutePoint> {
        val out = ArrayList<RoutePoint>()
        var i = 0
        var lat = 0
        var lon = 0
        while (i < encoded.length) {
            for (axis in 0..1) {
                var shift = 0
                var result = 0
                var b: Int
                do {
                    if (i >= encoded.length) throw IllegalArgumentException("truncated polyline")
                    b = encoded[i++].code - 63
                    result = result or ((b and 0x1f) shl shift)
                    shift += 5
                } while (b >= 0x20)
                val delta = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
                if (axis == 0) lat += delta else lon += delta
            }
            out.add(RoutePoint(lat / 1e6, lon / 1e6))
        }
        return out
    }
}
