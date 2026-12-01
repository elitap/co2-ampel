package io.github.elitap.co2ampel.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.elitap.co2ampel.domain.Level

/** Farben wie auf der Webseite (site/index.html, CSS-Variablen). */
@Immutable
data class Co2Colors(
    val bg: Color,
    val fg: Color,
    val muted: Color,
    val card: Color,
    val line: Color,
    val hintBar: Color = Color(0xFFF2C200),
)

val LightColors = Co2Colors(
    bg = Color(0xFFFBFEFB),
    fg = Color(0xFF191C1A),
    muted = Color(0xFF5B625D),
    card = Color(0xFFEEF3EF),
    line = Color(0xFF2E6B45),
)

val DarkColors = Co2Colors(
    bg = Color(0xFF191C1A),
    fg = Color(0xFFE1E3DF),
    muted = Color(0xFFA9B1AB),
    card = Color(0xFF242A26),
    line = Color(0xFF94D5A8),
)

val LocalCo2Colors = staticCompositionLocalOf { LightColors }

/** Feste Palette statt dynamischer Systemfarben, damit App und Webseite gleich aussehen. */
@Composable
fun Co2Theme(content: @Composable () -> Unit) {
    val c = if (isSystemInDarkTheme()) DarkColors else LightColors
    val base = if (c == DarkColors) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.line,
        onPrimary = c.bg,
        background = c.bg,
        onBackground = c.fg,
        surface = c.bg,
        onSurface = c.fg,
        surfaceVariant = c.card,
        onSurfaceVariant = c.muted,
        surfaceContainer = c.card,
        surfaceContainerHigh = c.card,
        surfaceContainerHighest = c.card,
        outline = c.muted,
    )
    CompositionLocalProvider(LocalCo2Colors provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Ampelfarben; Kontrast der Beschriftung (onLevelColor) jeweils >= 4.5:1 (WCAG AA). */
fun levelColor(level: Level): Color = when (level) {
    Level.GREEN -> Color(0xFF1E7E34)
    Level.YELLOW -> Color(0xFFF2C200)
    Level.RED -> Color(0xFFC62828)
    Level.UNKNOWN -> Color(0xFF757575)
}

fun onLevelColor(level: Level): Color = if (level == Level.YELLOW) Color(0xFF1A1A1A) else Color.White
