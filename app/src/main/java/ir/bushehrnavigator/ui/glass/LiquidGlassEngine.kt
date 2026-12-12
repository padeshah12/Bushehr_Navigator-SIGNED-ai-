package ir.bushehrnavigator.ui.glass

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.max

/**
 * Shared motion for the Bushehr Navigator Liquid Glass renderer. Every glass surface, the dock
 * and the sheet take their springs from here so the whole app moves as one system.
 * These are app-owned approximations of observable glass behavior, not Apple's private code.
 */
object LiquidGlassMotion {
    /** Touch down/up on a glass surface. Slightly bouncy so release feels liquid. */
    val press: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )

    /** Same interaction when system animations are off: no overshoot. */
    val pressReduced: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh
    )

    /** Selection changes such as dock items. Critically damped. */
    val selection: FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    /** Content size changes of a panel or sheet. */
    val panelResize: FiniteAnimationSpec<IntSize> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessLow
    )

    val panelResizeReduced: FiniteAnimationSpec<IntSize> = snap()

    /** Duration of one light sweep across a Prominent surface. */
    const val sheenSweepMillis = 7000
}

object LiquidGlassTokens {
    val edgeWidth = 1.dp
    val cardRadius = 30.dp
    val controlRadius = 24.dp
    val dockRadius = 30.dp
    const val pressScale = 0.975f

    /** Where the static light streak rests when the sweep is not running. */
    const val restingLight = 0.30f

    /** The sweep occupies the first part of each cycle; the rest is idle so it never nags. */
    const val sweepShare = 0.5f

    /**
     * Fill opacity per material. Tuned so onSurface text stays at least WCAG AA (4.5:1) on
     * Regular and Prominent, and at least 3:1 on Clear, over black, white and mid-grey map
     * imagery in both themes. GlassMaterialTest enforces this.
     */
    fun fillAlpha(style: GlassStyle, dark: Boolean): Float = when (style) {
        GlassStyle.Clear -> if (dark) 0.60f else 0.58f
        GlassStyle.Regular -> if (dark) 0.78f else 0.80f
        GlassStyle.Prominent -> if (dark) 0.90f else 0.92f
    }
}

val LocalGlassQuality = staticCompositionLocalOf { GlassQuality.Full }

/** Light-sweep position in 0..1, read from draw scopes only so it never recomposes anything. */
val LocalGlassLight = staticCompositionLocalOf<() -> Float> { RestingLight }

private val RestingLight: () -> Float = { LiquidGlassTokens.restingLight }

/**
 * Provides the device quality budget and one shared light-sweep clock for the whole app.
 * A single infinite transition drives every Prominent surface; when the budget does not allow
 * animation no transition is created at all.
 */
@Composable
fun GlassHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val quality = remember(context) { GlassQuality.fromSystem(context) }
    val light: () -> Float = if (quality.animatedSheen) {
        val transition = rememberInfiniteTransition(label = "glass-light")
        val phase = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(LiquidGlassMotion.sheenSweepMillis, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "glass-light-phase"
        )
        remember(phase) { { phase.value } }
    } else {
        RestingLight
    }
    CompositionLocalProvider(
        LocalGlassQuality provides quality,
        LocalGlassLight provides light,
        content = content
    )
}

/**
 * Paints one glass material: body gradient, accent wash, bottom glow, light streak, specular
 * rim, gradient edge and press highlight. Everything is drawn in a single cached pass; the
 * animated inputs ([light], [press]) are read at draw time so they never trigger recomposition.
 */
internal fun Modifier.glassDecor(
    spec: GlassSpec,
    shape: Shape,
    light: () -> Float,
    press: () -> Float
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val width = size.width
    val height = size.height
    val edgePx = LiquidGlassTokens.edgeWidth.toPx()
    val bandWidth = width * 0.34f

    val body = Brush.verticalGradient(listOf(spec.fillTop, spec.fillBottom))
    val wash = Brush.radialGradient(
        colors = listOf(spec.tint, Color.Transparent),
        center = Offset(width * 0.86f, height * 0.08f),
        radius = max(1f, max(width, height) * 0.55f)
    )
    val glow = Brush.verticalGradient(
        colors = listOf(Color.Transparent, spec.tint),
        startY = height * 0.6f,
        endY = max(height, 1f)
    )
    val streak = Brush.horizontalGradient(
        colors = listOf(Color.Transparent, spec.sheen, Color.Transparent),
        startX = 0f,
        endX = max(bandWidth, 1f)
    )
    val specular = Brush.horizontalGradient(
        colors = listOf(Color.Transparent, spec.specular, Color.Transparent)
    )
    val rim = Brush.linearGradient(
        colors = listOf(spec.rimStart, spec.rimMid, spec.rimEnd),
        start = Offset.Zero,
        end = Offset(width, height)
    )

    onDrawWithContent {
        drawOutline(outline, brush = body)
        drawOutline(outline, brush = wash)
        drawRect(brush = glow)

        val streakPosition = if (spec.animatedSheen) {
            light() / LiquidGlassTokens.sweepShare
        } else {
            LiquidGlassTokens.restingLight
        }
        if (streakPosition in 0f..1f) {
            translate(left = streakPosition * (width + bandWidth) - bandWidth) {
                drawRect(brush = streak, size = Size(bandWidth, height))
            }
        }

        drawContent()

        drawRect(brush = specular, size = Size(width, edgePx))
        // Stroke is doubled because the surface clips to its shape, hiding the outer half.
        drawOutline(outline, brush = rim, style = Stroke(width = edgePx * 2f))

        val pressed = press().coerceIn(0f, 1f)
        if (pressed > 0f) {
            drawOutline(outline, color = spec.pressOverlay, alpha = pressed)
        }
    }
}

/**
 * The single glass primitive of the app. Cards, panels, bars, chips and buttons are all built
 * on it so they share lighting, edges, shadows, springs and touch response.
 *
 * Press feedback (scale, shadow depth and highlight) is driven by one spring and applied in the
 * graphics layer, so touching a surface never recomposes its content.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LiquidGlassTokens.cardRadius),
    style: GlassStyle = GlassStyle.Regular,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val quality = LocalGlassQuality.current
    val light = LocalGlassLight.current
    val spec = rememberGlassSpec(style)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressState = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (quality.reduceMotion) LiquidGlassMotion.pressReduced else LiquidGlassMotion.press,
        label = "glass-press"
    )
    val glassShape = shape
    val reduceMotion = quality.reduceMotion

    Box(
        modifier = modifier
            .graphicsLayer {
                val progress = pressState.value
                val scale = if (reduceMotion) 1f else lerp(1f, LiquidGlassTokens.pressScale, progress)
                scaleX = scale
                scaleY = scale
                shadowElevation = lerp(
                    spec.elevation.toPx(),
                    spec.pressedElevation.toPx(),
                    progress.coerceIn(0f, 1f)
                ).coerceAtLeast(0f)
                this.shape = glassShape
                clip = true
                ambientShadowColor = spec.ambientShadow
                spotShadowColor = spec.spotShadow
            }
            .glassDecor(spec, glassShape, light) { pressState.value }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClickLabel = onClickLabel,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        content = content
    )
}
