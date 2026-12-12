package ir.bushehrnavigator.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal val GlassLightColors = lightColorScheme(
    primary = Color(0xFF087E78),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4F2ED),
    onPrimaryContainer = Color(0xFF073F3B),
    secondary = Color(0xFF587987),
    onSecondary = Color.White,
    background = Color(0xFFF2F6F5),
    onBackground = Color(0xFF14201F),
    surface = Color(0xFFF9FCFB),
    onSurface = Color(0xFF14201F),
    surfaceVariant = Color(0xFFE5EFEC),
    onSurfaceVariant = Color(0xFF526461),
    outline = Color(0xFF9AAEAA)
)

internal val GlassDarkColors = darkColorScheme(
    primary = Color(0xFF75DCCF),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF15564F),
    onPrimaryContainer = Color(0xFFC1F4EC),
    secondary = Color(0xFFA8CDD5),
    onSecondary = Color(0xFF17363D),
    background = Color(0xFF0D1717),
    onBackground = Color(0xFFE7F2EF),
    surface = Color(0xFF172322),
    onSurface = Color(0xFFE7F2EF),
    surfaceVariant = Color(0xFF263634),
    onSurfaceVariant = Color(0xFFB5C9C4),
    outline = Color(0xFF526965)
)

@Composable
fun BushehrNavigatorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) GlassDarkColors else GlassLightColors,
        content = content
    )
}
