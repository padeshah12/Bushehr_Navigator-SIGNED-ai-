package ir.bushehrnavigator.ui.glass

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Shared motion and material constants for the Bushehr Navigator Liquid Glass renderer.
 * These are app-owned approximations of observable glass behavior, not Apple's private code.
 */
object LiquidGlassMotion {
    val press = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )
    val selection = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
    val panelResize = spring<IntSize>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessLow
    )
}

object LiquidGlassTokens {
    val edgeWidth = 1.dp
    val cardRadius = 30.dp
    val controlRadius = 24.dp
    val pressScale = 0.975f
    const val shimmerAlpha = 0.15f
    const val rimAlpha = 0.72f
}

/**
 * Lightweight animated specular/refraction pass drawn inside each glass surface.
 * It remains available on Android versions without platform backdrop-blur APIs.
 */
@Composable
fun LiquidGlassRefraction(
    phase: Float,
    modifier: Modifier = Modifier,
    shape: Shape
) {
    Canvas(modifier = modifier.clip(shape)) {
        val bandWidth = size.width * 0.30f
        val travel = size.width + bandWidth
        val left = phase.coerceIn(0f, 1f) * travel - bandWidth
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = LiquidGlassTokens.shimmerAlpha),
                    Color.White.copy(alpha = 0.035f),
                    Color.Transparent
                ),
                start = Offset(left, 0f),
                end = Offset(left + bandWidth, size.height)
            ),
            topLeft = Offset(left, 0f),
            size = Size(bandWidth, size.height),
            cornerRadius = CornerRadius(28.dp.toPx())
        )
        drawRoundRect(
            brush = Brush.horizontalGradient(
                listOf(
                    Color.White.copy(alpha = 0.0f),
                    Color.White.copy(alpha = LiquidGlassTokens.rimAlpha * 0.22f),
                    Color.White.copy(alpha = 0.0f)
                )
            ),
            topLeft = Offset(0f, 0f),
            size = Size(size.width, 1.dp.toPx())
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(size.width * 0.86f, size.height * 0.12f),
                radius = size.minDimension * 0.72f
            ),
            radius = size.minDimension * 0.72f,
            center = Offset(size.width * 0.86f, size.height * 0.12f)
        )
    }
}
