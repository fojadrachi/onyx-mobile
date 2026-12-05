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
    val track = Color(0x26FFFFFF)
    val text = Color(0xFFF2F2F5)
    val textDim = Color(0xFF9A9AA6)
    val textFaint = Color(0xFF6B6B76)
    val violet = Color(0xFF8B7CF6)
    val violetHover = Color(0xFFA397FF)
    /** „Goldenes Onyx“ */
    val gold = Color(0xFFE8B84A)
    val goldHover = Color(0xFFF5CF6E)
    val onAccent = Color(0xFF0B0B0E)
    val error = Color(0xFFF87171)
}

/** Akzentfarbe (Violett oder Gold). */
val accent: Color @Composable get() = MaterialTheme.colorScheme.primary

@Composable
fun OnyxTheme(gold: Boolean = false, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = if (gold) Onyx.gold else Onyx.violet,
        onPrimary = Onyx.onAccent,
        secondary = if (gold) Onyx.goldHover else Onyx.violetHover,
        onSecondary = Onyx.onAccent,
        secondaryContainer = Onyx.surfaceHover,
        onSecondaryContainer = Onyx.text,
        background = Onyx.bg,
        onBackground = Onyx.text,
        surface = Onyx.panel,
        onSurface = Onyx.text,
        surfaceVariant = Onyx.surface,
        onSurfaceVariant = Onyx.textDim,
        surfaceContainer = Onyx.panel,
        surfaceContainerLow = Onyx.panel,
        surfaceContainerHigh = Onyx.surface,
        surfaceContainerHighest = Onyx.surfaceHover,
        outline = Onyx.textFaint,
        outlineVariant = Onyx.line,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
