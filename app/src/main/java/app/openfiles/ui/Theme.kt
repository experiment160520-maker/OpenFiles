package app.openfiles.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.openfiles.data.ThemeMode

class AppTheme(val name: String, val accent: Color, val barA: Color, val barB: Color)

val AppThemes = listOf(
    AppTheme("Teal", Color(0xFF009688), Color(0xFF2B2B2B), Color(0xFF1F4B46)),
    AppTheme("Ocean", Color(0xFF1E88E5), Color(0xFF1A2433), Color(0xFF1E4A7A)),
    AppTheme("Purple", Color(0xFF8E24AA), Color(0xFF2A1B33), Color(0xFF5A2D7A)),
    AppTheme("Sunset", Color(0xFFFF7043), Color(0xFF33211B), Color(0xFF7A3A22)),
    AppTheme("Rose", Color(0xFFEC407A), Color(0xFF331B25), Color(0xFF7A2447)),
    AppTheme("Emerald", Color(0xFF43A047), Color(0xFF1B2B1E), Color(0xFF22592D)),
    AppTheme("Midnight", Color(0xFF00BCD4), Color(0xFF000000), Color(0xFF0B2A36)),
)
val LocalAppTheme = staticCompositionLocalOf { AppThemes[0] }

val FolderTan = Color(0xFFE5B567)
val ImgPurple = Color(0xFF8E4585); val AudioGreen = Color(0xFF4C9F8E); val DocOrange = Color(0xFFD8602B)
val SheetGreen = Color(0xFF5FA844); val TextBlue = Color(0xFF3A7FB5); val VideoRed = Color(0xFFC62828)

/** The current accent colour (follows the chosen theme and animates when it changes). */
val Teal: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/** Toolbar background: same dark bar as before, with a slow colour shift. Drawn in the draw phase, so it never recomposes. */
@Composable
fun Modifier.toolbarBackground(animate: Boolean): Modifier {
    val t = LocalAppTheme.current
    val a by animateColorAsState(t.barA, tween(600), label = "barA")
    val b by animateColorAsState(t.barB, tween(600), label = "barB")
    val shift: State<Float>? = if (animate)
        rememberInfiniteTransition(label = "bar").animateFloat(0f, 1f, infiniteRepeatable(tween(8000, easing = LinearEasing), RepeatMode.Reverse), label = "shift")
    else null
    return this.drawBehind {
        val s = shift?.value ?: 0f
        drawRect(Brush.horizontalGradient(listOf(lerp(a, b, s), lerp(b, a, s))))
    }
}

@Composable
fun OpenFilesTheme(mode: ThemeMode, themeId: Int, content: @Composable () -> Unit) {
    val theme = AppThemes[themeId.coerceIn(0, AppThemes.lastIndex)]
    val accent by animateColorAsState(theme.accent, tween(600), label = "accent")
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; else -> true }
    val black = mode == ThemeMode.BLACK
    val scheme = if (dark) darkColorScheme(primary = accent,
        background = if (black) Color.Black else Color(0xFF121212), surface = if (black) Color.Black else Color(0xFF121212),
        onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Color(0xFFB0B0B0), outlineVariant = Color(0xFF3A3A3A),
        surfaceContainer = if (black) Color(0xFF0A0A0A) else Color(0xFF1E1E1E), surfaceContainerHigh = if (black) Color(0xFF141414) else Color(0xFF242424))
    else lightColorScheme(primary = accent, background = Color.White, surface = Color.White,
        onSurface = Color(0xFF111111), onBackground = Color(0xFF111111), onSurfaceVariant = Color(0xFF757575),
        outlineVariant = Color(0xFFE0E0E0), surfaceContainer = Color(0xFFF2F2F2), surfaceContainerHigh = Color.White)
    CompositionLocalProvider(LocalAppTheme provides theme) { MaterialTheme(colorScheme = scheme, content = content) }
}
