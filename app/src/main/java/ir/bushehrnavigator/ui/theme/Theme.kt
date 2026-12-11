package ir.bushehrnavigator.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF087E78),
    onPrimary = Color.White,
    secondary = Color(0xFF4D7180),
    background = Color(0xFFF6F8F7),
    surface = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF69D6C8),
    secondary = Color(0xFF9CC9D6),
    background = Color(0xFF101817),
    surface = Color(0xFF192321)
)

@Composable
fun BushehrNavigatorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
