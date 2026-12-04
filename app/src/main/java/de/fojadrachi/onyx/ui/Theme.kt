package de.fojadrachi.onyx.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Farben wie in der Windows-App (ui/theme.slint): tiefes Schwarz mit kühlem Violett. */
object Onyx {
    val bg = Color(0xFF09090B)
    val panel = Color(0xFF111114)
    val surface = Color(0xFF1A1A1F)
    val surfaceHover = Color(0xFF222228)
    val line = Color(0x12FFFFFF)
    val text = Color(0xFFF2F2F5)
    val textDim = Color(0xFF9A9AA6)
    val textFaint = Color(0xFF6B6B76)
    val accent = Color(0xFF8B7CF6)
    val accentHover = Color(0xFFA397FF)
    val onAccent = Color(0xFF0B0B0E)
}

private val scheme = darkColorScheme(
    primary = Onyx.accent,
    onPrimary = Onyx.onAccent,
    secondary = Onyx.accentHover,
    onSecondary = Onyx.onAccent,
    background = Onyx.bg,
    onBackground = Onyx.text,
    surface = Onyx.panel,
    onSurface = Onyx.text,
    surfaceVariant = Onyx.surface,
    onSurfaceVariant = Onyx.textDim,
    surfaceContainer = Onyx.panel,
    surfaceContainerHigh = Onyx.surface,
    outline = Onyx.textFaint,
    outlineVariant = Onyx.line,
)

@Composable
fun OnyxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
