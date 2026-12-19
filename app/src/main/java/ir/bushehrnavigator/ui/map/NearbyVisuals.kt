package ir.bushehrnavigator.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath

/** Icon and colour per Nearby category, shared by the chips, the list and the map pins so they always match. */
data class NearbyStyle(val icon: ImageVector, val argb: Int)

object NearbyVisuals {
    private val styles: Map<String, NearbyStyle> = mapOf(
        "fuel" to NearbyStyle(Icons.Default.LocalGasStation, 0xFF2D7FF9.toInt()),
        "restaurant" to NearbyStyle(Icons.Default.Restaurant, 0xFFFF9500.toInt()),
        "cafe" to NearbyStyle(Icons.Default.LocalCafe, 0xFFB5651D.toInt()),
        "hotel" to NearbyStyle(Icons.Default.Hotel, 0xFF8E5BE8.toInt()),
        "parking" to NearbyStyle(Icons.Default.LocalParking, 0xFF5B6B7A.toInt()),
        "shop" to NearbyStyle(Icons.Default.ShoppingCart, 0xFFE8478B.toInt()),
        "park" to NearbyStyle(Icons.Default.Park, 0xFF2E9E57.toInt()),
        "pharmacy" to NearbyStyle(Icons.Default.LocalPharmacy, 0xFFE53935.toInt())
    )

    fun of(id: String): NearbyStyle = styles[id] ?: styles.getValue("shop")

    fun imageName(id: String) = "nearby-pin-$id"

    /** A round coloured pin with the white category glyph, drawn from the same vector as the chip icon. */
    fun pinBitmap(id: String, sizePx: Int = 72): Bitmap {
        val style = of(id)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = sizePx / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(c, c, c, paint)
        paint.color = style.argb
        canvas.drawCircle(c, c, c - sizePx * 0.06f, paint)
        // glyph: every filled path of the vector, scaled from its viewport to ~52% of the pin
        val vector = style.icon
        val scale = (sizePx * 0.52f) / vector.viewportWidth
        val offset = (sizePx - vector.viewportWidth * scale) / 2f
        paint.color = android.graphics.Color.WHITE
        canvas.save()
        canvas.translate(offset, offset)
        canvas.scale(scale, scale)
        fun draw(node: VectorNode) {
            when (node) {
                is VectorGroup -> node.forEach { draw(it) }
                is VectorPath -> {
                    val path = PathParser().addPathNodes(node.pathData).toPath()
                    path.fillType = node.pathFillType
                    canvas.drawPath(path.asAndroidPath(), paint)
                }
            }
        }
        vector.root.forEach { draw(it) }
        canvas.restore()
        return bmp
    }
}
