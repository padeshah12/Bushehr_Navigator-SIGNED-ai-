package ir.bushehrnavigator.ui.glass

import android.app.ActivityManager
import android.content.Context
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The three glass materials of the Bushehr Navigator design system.
 *
 * - [Clear]: lightest, for small floating controls that sit directly on the map.
 * - [Regular]: default for cards and panels.
 * - [Prominent]: densest, for the dock, bottom sheet and guidance banner where legibility
 *   matters most. It is the only material that carries the animated light sweep.
 */
enum class GlassStyle { Clear, Regular, Prominent }

/**
 * Device-dependent rendering budget. Resolved once per process by [GlassHost].
 *
 * @property animatedSheen whether Prominent surfaces may run the continuous light sweep.
 * @property reduceMotion whether press scaling and size animations are replaced by calm variants
 *   (system animations are disabled).
 * @property richShadows whether full-depth shadows are used; mid-range and low-RAM devices use
 *   shallower ones because every shadow is an extra render pass.
 */
@Immutable
data class GlassQuality(
    val animatedSheen: Boolean,
    val reduceMotion: Boolean,
    val richShadows: Boolean
) {
    companion object {
        val Full = GlassQuality(animatedSheen = true, reduceMotion = false, richShadows = true)

        /** Pure policy so it can be unit tested without a device. */
        fun resolve(lowRamDevice: Boolean, memoryClassMb: Int, animatorScale: Float): GlassQuality {
            val reduceMotion = animatorScale <= 0f
            val constrained = lowRamDevice || memoryClassMb < CONSTRAINED_MEMORY_CLASS_MB
            return GlassQuality(
                animatedSheen = !reduceMotion && !constrained,
                reduceMotion = reduceMotion,
                richShadows = !constrained
            )
        }

        fun fromSystem(context: Context): GlassQuality {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            return resolve(
                lowRamDevice = activityManager?.isLowRamDevice ?: false,
                memoryClassMb = activityManager?.memoryClass ?: Int.MAX_VALUE,
                animatorScale = scale
            )
        }

        private const val CONSTRAINED_MEMORY_CLASS_MB = 128
    }
}

/** Fully resolved paint parameters of one glass material in one theme. */
@Immutable
class GlassSpec(
    val fillTop: Color,
    val fillBottom: Color,
    val tint: Color,
    val sheen: Color,
    val specular: Color,
    val rimStart: Color,
    val rimMid: Color,
    val rimEnd: Color,
    val pressOverlay: Color,
    val ambientShadow: Color,
    val spotShadow: Color,
    val elevation: Dp,
    val pressedElevation: Dp,
    val animatedSheen: Boolean
)

private fun Color.withAlpha(alpha: Float): Color = copy(alpha = alpha.coerceIn(0f, 1f))

/**
 * Builds the paint parameters of a material. Pure and deterministic.
 *
 * There is no backdrop sampling on any API level: the glass is a frosted tint whose opacity is
 * tuned so [androidx.compose.material3.ColorScheme.onSurface] keeps WCAG contrast over any map
 * imagery (verified in GlassMaterialTest). True backdrop blur needs the map texture and is
 * deferred until the map renderer is integrated.
 */
fun glassSpec(
    style: GlassStyle,
    dark: Boolean,
    accent: Color,
    surface: Color,
    outline: Color,
    quality: GlassQuality
): GlassSpec {
    val alpha = LiquidGlassTokens.fillAlpha(style, dark)
    val fillTop = lerpColor(surface, Color.White, if (dark) 0.07f else 0.45f).withAlpha(alpha)
    val fillBottom = surface.withAlpha(alpha)

    val tintStrength = when (style) {
        GlassStyle.Clear -> 0.6f
        GlassStyle.Regular -> 1f
        GlassStyle.Prominent -> 1.25f
    }
    val rimBoost = when (style) {
        GlassStyle.Clear -> 1.2f
        GlassStyle.Regular -> 1f
        GlassStyle.Prominent -> 1.1f
    }

    val rimStart: Color
    val rimMid: Color
    val rimEnd: Color
    if (dark) {
        rimStart = Color.White.withAlpha(0.34f * rimBoost)
        rimMid = accent.withAlpha(0.46f * rimBoost)
        rimEnd = Color.White.withAlpha(0.08f * rimBoost)
    } else {
        rimStart = Color.White.withAlpha(0.90f)
        rimMid = accent.withAlpha(0.30f * rimBoost)
        rimEnd = outline.withAlpha(0.22f * rimBoost)
    }

    val restElevation: Float
    val pressedElevation: Float
    when (style) {
        GlassStyle.Clear -> { restElevation = 6f; pressedElevation = 3f }
        GlassStyle.Regular -> { restElevation = 14f; pressedElevation = 7f }
        GlassStyle.Prominent -> { restElevation = 22f; pressedElevation = 11f }
    }
    val shadowScale = if (quality.richShadows) 1f else 0.5f

    return GlassSpec(
        fillTop = fillTop,
        fillBottom = fillBottom,
        tint = accent.withAlpha((if (dark) 0.14f else 0.10f) * tintStrength),
        sheen = Color.White.withAlpha(if (dark) 0.07f else 0.20f),
        specular = Color.White.withAlpha(if (dark) 0.38f else 0.95f),
        rimStart = rimStart,
        rimMid = rimMid,
        rimEnd = rimEnd,
        pressOverlay = if (dark) Color.White.withAlpha(0.08f) else accent.withAlpha(0.10f),
        ambientShadow = if (dark) Color.Black.withAlpha(0.35f) else accent.withAlpha(0.14f),
        spotShadow = if (dark) Color.Black.withAlpha(0.50f) else Color.Black.withAlpha(0.22f),
        elevation = (restElevation * shadowScale).dp,
        pressedElevation = (pressedElevation * shadowScale).dp,
        animatedSheen = style == GlassStyle.Prominent && quality.animatedSheen
    )
}

/** Resolves the material for the current Material theme (light or dark) and device quality. */
@Composable
fun rememberGlassSpec(style: GlassStyle): GlassSpec {
    val colors = MaterialTheme.colorScheme
    val quality = LocalGlassQuality.current
    val dark = colors.background.luminance() < 0.5f
    return remember(style, dark, colors.primary, colors.surface, colors.outline, quality) {
        glassSpec(style, dark, colors.primary, colors.surface, colors.outline, quality)
    }
}
