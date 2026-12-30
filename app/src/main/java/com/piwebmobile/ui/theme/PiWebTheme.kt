/**
 * Modern white Material 3 theme aligned with upstream `agegr/pi-web` default light tokens
 * (`--bg: #ffffff`, `--border: #e0e0e0`, `--text: #1a1a1a`, `--accent: #245bce`).
 *
 * Visual policy: pure white primary canvas, restrained light-neutral borders/surfaces,
 * and minimal blue accents reserved strictly for active indicators and key primary actions.
 */
package com.piwebmobile.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object PiWebPalette {
    val Bg = Color(0xFFFFFFFF)
    val BgSubtle = Color(0xFFFAFAFA)
    val BgPanel = Color(0xFFF7F8FA)
    val BgHover = Color(0xFFF2F3F5)
    val BgSelected = Color(0xFFECEEF1)
    val Border = Color(0xFFE5E7EB)
    val BorderStrong = Color(0xFFD5D9E0)

    val Text = Color(0xFF1A1A1A)
    val TextMuted = Color(0xFF515C6B)
    val TextDim = Color(0xFF6B7280)

    // Minimal blue accent (aligned with pi-web --accent)
    val Accent = Color(0xFF245BCE)
    val AccentSoft = Color(0xFFEFF4FF)

    // Semantic status colors (aligned with pi-web WCAG AA light tokens)
    val Danger = Color(0xFFB71C1C)
    val DangerBg = Color(0xFFFEF2F2)
    val DangerBorder = Color(0xFFFECACA)
    val Success = Color(0xFF166534)
    val SuccessBg = Color(0xFFF0FDF4)
    val SuccessBorder = Color(0xFFBBF7D0)
    val Warning = Color(0xFF9A4A00)
}

private val PiWebLightColorScheme = lightColorScheme(
    primary = PiWebPalette.Accent,
    onPrimary = Color.White,
    primaryContainer = PiWebPalette.AccentSoft,
    onPrimaryContainer = PiWebPalette.Accent,
    secondary = PiWebPalette.Text,
    onSecondary = Color.White,
    secondaryContainer = PiWebPalette.BgPanel,
    onSecondaryContainer = PiWebPalette.Text,
    tertiary = Color(0xFF374151),
    onTertiary = Color.White,
    tertiaryContainer = PiWebPalette.BgPanel,
    onTertiaryContainer = PiWebPalette.Text,
    background = PiWebPalette.Bg,
    onBackground = PiWebPalette.Text,
    surface = PiWebPalette.Bg,
    onSurface = PiWebPalette.Text,
    surfaceVariant = PiWebPalette.BgPanel,
    onSurfaceVariant = PiWebPalette.TextMuted,
    surfaceContainerLowest = PiWebPalette.Bg,
    surfaceContainerLow = PiWebPalette.BgSubtle,
    surfaceContainer = PiWebPalette.BgPanel,
    surfaceContainerHigh = PiWebPalette.BgHover,
    surfaceContainerHighest = PiWebPalette.BgSelected,
    outline = PiWebPalette.BorderStrong,
    outlineVariant = PiWebPalette.Border,
    error = PiWebPalette.Danger,
    onError = Color.White,
    errorContainer = PiWebPalette.DangerBg,
    onErrorContainer = PiWebPalette.Danger,
)

private val PiWebShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp),
)

@Composable
fun piWebCardColors(containerColor: Color = PiWebPalette.Bg): CardColors =
    CardDefaults.cardColors(
        containerColor = containerColor,
        contentColor = PiWebPalette.Text,
    )

fun piWebCardBorder(color: Color = PiWebPalette.Border): BorderStroke =
    BorderStroke(1.dp, color)

@Composable
fun PiWebMobileTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = PiWebLightColorScheme,
        shapes = PiWebShapes,
        content = content,
    )
}
