package ir.bushehrnavigator.ui.glass

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import ir.bushehrnavigator.ui.theme.GlassDarkColors
import ir.bushehrnavigator.ui.theme.GlassLightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class GlassMaterialTest {

    private val themes: List<Pair<Boolean, ColorScheme>> =
        listOf(false to GlassLightColors, true to GlassDarkColors)

    /** Backdrops a map can realistically show behind glass: dark imagery, snow/sand, mid tones. */
    private val backdrops = listOf(Color.Black, Color.White, Color(0xFF808080))

    private fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun over(foreground: Color, background: Color): Color {
        val a = foreground.alpha
        return Color(
            red = foreground.red * a + background.red * (1f - a),
            green = foreground.green * a + background.green * (1f - a),
            blue = foreground.blue * a + background.blue * (1f - a),
            alpha = 1f
        )
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun specFor(style: GlassStyle, dark: Boolean, scheme: ColorScheme, quality: GlassQuality = GlassQuality.Full) =
        glassSpec(style, dark, scheme.primary, scheme.surface, scheme.outline, quality)

    private fun worstContrast(spec: GlassSpec, ink: Color): Double =
        backdrops.minOf { backdrop ->
            min(
                contrast(over(spec.fillTop, backdrop), ink),
                contrast(over(spec.fillBottom, backdrop), ink)
            )
        }

    @Test
    fun materialsGetMoreOpaqueFromClearToProminentInBothThemes() {
        for (dark in listOf(false, true)) {
            val clear = LiquidGlassTokens.fillAlpha(GlassStyle.Clear, dark)
            val regular = LiquidGlassTokens.fillAlpha(GlassStyle.Regular, dark)
            val prominent = LiquidGlassTokens.fillAlpha(GlassStyle.Prominent, dark)
            assertTrue(clear < regular)
            assertTrue(regular < prominent)
        }
    }

    @Test
    fun regularAndProminentKeepBodyTextAtWcagAaOverAnyBackdrop() {
        for ((dark, scheme) in themes) {
            for (style in listOf(GlassStyle.Regular, GlassStyle.Prominent)) {
                val ratio = worstContrast(specFor(style, dark, scheme), scheme.onSurface)
                assertTrue("$style dark=$dark contrast=$ratio", ratio >= 4.5)
            }
        }
    }

    @Test
    fun clearKeepsIconsAtThreeToOneOverAnyBackdrop() {
        for ((dark, scheme) in themes) {
            val ratio = worstContrast(specFor(GlassStyle.Clear, dark, scheme), scheme.onSurface)
            assertTrue("Clear dark=$dark contrast=$ratio", ratio >= 3.0)
        }
    }

    @Test
    fun pressedElevationIsShallowerThanResting() {
        for ((dark, scheme) in themes) {
            for (style in GlassStyle.entries) {
                val spec = specFor(style, dark, scheme)
                assertTrue(spec.pressedElevation.value < spec.elevation.value)
            }
        }
    }

    @Test
    fun constrainedDevicesGetShallowerShadows() {
        val constrained = GlassQuality.resolve(lowRamDevice = true, memoryClassMb = 256, animatorScale = 1f)
        for ((dark, scheme) in themes) {
            for (style in GlassStyle.entries) {
                val full = specFor(style, dark, scheme)
                val reduced = specFor(style, dark, scheme, constrained)
                assertEquals(full.elevation.value * 0.5f, reduced.elevation.value, 0.001f)
            }
        }
    }

    @Test
    fun onlyProminentSurfacesAnimateTheirLight() {
        val scheme = GlassLightColors
        assertFalse(specFor(GlassStyle.Clear, false, scheme).animatedSheen)
        assertFalse(specFor(GlassStyle.Regular, false, scheme).animatedSheen)
        assertTrue(specFor(GlassStyle.Prominent, false, scheme).animatedSheen)

        val still = GlassQuality.resolve(lowRamDevice = false, memoryClassMb = 256, animatorScale = 0f)
        assertFalse(specFor(GlassStyle.Prominent, false, scheme, still).animatedSheen)
    }

    @Test
    fun qualityFollowsDeviceCapabilityAndSystemAnimationSetting() {
        val capable = GlassQuality.resolve(lowRamDevice = false, memoryClassMb = 256, animatorScale = 1f)
        assertEquals(GlassQuality.Full, capable)

        val animationsOff = GlassQuality.resolve(lowRamDevice = false, memoryClassMb = 256, animatorScale = 0f)
        assertTrue(animationsOff.reduceMotion)
        assertFalse(animationsOff.animatedSheen)

        val lowRam = GlassQuality.resolve(lowRamDevice = true, memoryClassMb = 512, animatorScale = 1f)
        assertFalse(lowRam.animatedSheen)
        assertFalse(lowRam.richShadows)
        assertFalse(lowRam.reduceMotion)

        val smallHeap = GlassQuality.resolve(lowRamDevice = false, memoryClassMb = 96, animatorScale = 1f)
        assertFalse(smallHeap.richShadows)
    }
}
