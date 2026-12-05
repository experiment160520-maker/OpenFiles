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
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import app.openfiles.data.ThemeMode

/**
 * Colour themes. "Classic" is exactly the reference look (charcoal bar, teal accent, red house, tan folders).
 * The others are vivid: saturated flowing toolbar, tinted surfaces and dividers, themed folders / house icon / tile borders.
 */
class AppTheme(val name: String, val accent: Color, val barA: Color, val barB: Color, val vivid: Boolean = true) {
    val folder: Color get() = if (vivid) lerp(accent, Color.White, 0.25f) else Color(0xFFE5B567)
    val home: Color get() = if (vivid) accent else Color(0xFFE53935)
}

val AppThemes = listOf(
    AppTheme("Classic", Color(0xFF009688), Color(0xFF2B2B2B), Color(0xFF284A47), vivid = false),
    AppTheme("Aurora", Color(0xFF00BFA5), Color(0xFF0B3D4A), Color(0xFF00B894)),
    AppTheme("Ocean", Color(0xFF1E88E5), Color(0xFF0D2B52), Color(0xFF2196F3)),
    AppTheme("Sunset", Color(0xFFFF6F43), Color(0xFF8A2D3B), Color(0xFFF08A3C)),
    AppTheme("Berry", Color(0xFFD81B60), Color(0xFF4A148C), Color(0xFFE91E63)),
    AppTheme("Forest", Color(0xFF43A047), Color(0xFF0F3320), Color(0xFF3FA66B)),
    AppTheme("Royal", Color(0xFF7E57C2), Color(0xFF2A1670), Color(0xFF8E6CE0)),
    AppTheme("Gold", Color(0xFFF9A825), Color(0xFF3A2A00), Color(0xFFC98A12)),
    AppTheme("Midnight", Color(0xFF00E5FF), Color(0xFF000000), Color(0xFF0B3A4A)),
)
val LocalAppTheme = staticCompositionLocalOf { AppThemes[0] }

val FolderTan = Color(0xFFE5B567)
val ImgPurple = Color(0xFF8E4585); val AudioGreen = Color(0xFF4C9F8E); val DocOrange = Color(0xFFD8602B)
val SheetGreen = Color(0xFF5FA844); val TextBlue = Color(0xFF3A7FB5); val VideoRed = Color(0xFFC62828)

/** The current accent colour (follows the chosen theme and animates when it changes). */
val Teal: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/**
 * Toolbar background. When animation is on, a two-colour gradient slowly flows across the bar (drawn in the draw
 * phase, so it never causes recomposition). When off, the bar is a still gradient.
 */
@Composable
fun Modifier.toolbarBackground(animate: Boolean): Modifier {
    val t = LocalAppTheme.current
    val a by animateColorAsState(t.barA, tween(600), label = "barA")
    val b by animateColorAsState(t.barB, tween(600), label = "barB")
    val shift: State<Float>? = if (animate)
        rememberInfiniteTransition(label = "bar").animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse), label = "shift")
    else null
    return this.drawBehind {
        val w = size.width
        val s = shift?.value ?: 0.35f
        drawRect(Brush.horizontalGradient(listOf(a, b, a, b), startX = -w + s * w, endX = w + s * w, tileMode = TileMode.Mirror))
    }
}

@Composable
fun OpenFilesTheme(mode: ThemeMode, themeId: Int, content: @Composable () -> Unit) {
    val theme = AppThemes[themeId.coerceIn(0, AppThemes.lastIndex)]
    val accent by animateColorAsState(theme.accent, tween(600), label = "accent")
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; else -> true }
    val black = mode == ThemeMode.BLACK
    val k = if (theme.vivid) 1f else 0f   // how much the theme tints surfaces

    val scheme = if (dark) {
        val base = if (black) Color.Black else Color(0xFF121212)
        val bg = lerp(base, accent, 0.07f * k)
        darkColorScheme(primary = accent, background = bg, surface = bg,
            onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Color(0xFFB8B8B8),
            outlineVariant = lerp(Color(0xFF3A3A3A), accent, 0.22f * k),
            surfaceContainer = lerp(if (black) Color(0xFF0A0A0A) else Color(0xFF1E1E1E), accent, 0.10f * k),
            surfaceContainerHigh = lerp(if (black) Color(0xFF141414) else Color(0xFF242424), accent, 0.12f * k))
    } else {
        val bg = lerp(Color.White, accent, 0.045f * k)
        lightColorScheme(primary = accent, background = bg, surface = bg,
            onSurface = Color(0xFF111111), onBackground = Color(0xFF111111), onSurfaceVariant = Color(0xFF6B6B6B),
            outlineVariant = lerp(Color(0xFFE0E0E0), accent, 0.30f * k),
            surfaceContainer = lerp(Color(0xFFF2F2F2), accent, 0.12f * k), surfaceContainerHigh = lerp(Color.White, accent, 0.06f * k))
    }

    // status bar takes the theme colour (Classic keeps the original near-black)
    val view = LocalView.current
    SideEffect {
        runCatching { view.context.findActivity().window.statusBarColor = (if (theme.vivid) theme.barA else Color(0xFF121212)).toArgb() }
    }
    CompositionLocalProvider(LocalAppTheme provides theme) { MaterialTheme(colorScheme = scheme, content = content) }
}
