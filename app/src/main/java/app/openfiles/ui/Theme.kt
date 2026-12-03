package app.openfiles.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Toolbar = Color(0xFF2B2B2B)
val FolderTan = Color(0xFFE5B567); val Teal = Color(0xFF009688)
val ImgPurple = Color(0xFF8E4585); val AudioGreen = Color(0xFF4C9F8E); val DocOrange = Color(0xFFD8602B)
val SheetGreen = Color(0xFF5FA844); val TextBlue = Color(0xFF3A7FB5); val VideoRed = Color(0xFFC62828)

/** Default = light content under a dark toolbar, exactly like the reference screenshots. Dark mode is optional. */
@Composable fun OpenFilesTheme(dark: Boolean, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (dark) darkColorScheme(primary = Teal, background = Color(0xFF121212), surface = Color(0xFF121212),
        onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Color(0xFFB0B0B0),
        outlineVariant = Color(0xFF3A3A3A), surfaceContainer = Color(0xFF1E1E1E), surfaceContainerHigh = Color(0xFF1E1E1E))
    else lightColorScheme(primary = Teal, background = Color.White, surface = Color.White,
        onSurface = Color(0xFF111111), onBackground = Color(0xFF111111), onSurfaceVariant = Color(0xFF757575),
        outlineVariant = Color(0xFFE0E0E0), surfaceContainer = Color(0xFFF2F2F2), surfaceContainerHigh = Color(0xFFFFFFFF)),
    content = content)
