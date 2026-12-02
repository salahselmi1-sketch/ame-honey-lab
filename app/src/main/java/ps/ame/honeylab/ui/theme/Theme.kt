package ps.ame.honeylab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val HoneyGold = Color(0xFFD4A017)
val HoneyAmber = Color(0xFFB8740E)
val HoneyDark = Color(0xFF111111)
val HoneyCream = Color(0xFFFFFBF2)
val AlertRed = Color(0xFFC62828)
val WarnOrange = Color(0xFFEF6C00)
val OkGreen = Color(0xFF2E7D32)

private val Light = lightColorScheme(
    primary = HoneyAmber, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE6A8), onPrimaryContainer = HoneyDark,
    secondary = HoneyGold, onSecondary = HoneyDark,
    background = HoneyCream, onBackground = HoneyDark,
    surface = Color.White, onSurface = HoneyDark,
    surfaceVariant = Color(0xFFF6EBD3), onSurfaceVariant = Color(0xFF4A3F2A),
)

private val Dark = darkColorScheme(
    primary = HoneyGold, onPrimary = HoneyDark,
    primaryContainer = Color(0xFF5C4300), onPrimaryContainer = Color(0xFFFFE6A8),
    secondary = HoneyAmber, onSecondary = Color.White,
    background = Color(0xFF121212), onBackground = Color(0xFFF2EAD8),
    surface = Color(0xFF1C1A16), onSurface = Color(0xFFF2EAD8),
    surfaceVariant = Color(0xFF2B261C), onSurfaceVariant = Color(0xFFDCCFB0),
)

@Composable
fun HoneyLabTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
