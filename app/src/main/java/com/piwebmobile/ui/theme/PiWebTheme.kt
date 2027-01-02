// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Multi-theme Material 3 & sharp-cornered design system aligned 1:1 with upstream `agegr/pi-web`
 * (`lib/theme.ts` & `app/globals.css`).
 *
 * Supports all 14 upstream theme preferences:
 * - `auto` (Follow System)
 * - 5 light palettes: `light`, `mist`, `lilac`, `sand`, `rose`
 * - 5 dark palettes: `dark`, `pine`, `dusk`, `ember`, `slate`
 * - 3 specialized palettes: `contrast-light`, `contrast-dark`, `zenburn`
 *
 * Visual policy: crisp 90-degree right angles (`RectangleShape`), zero shadows, and edge-to-edge
 * hairline-divided sections without floating rounded cards or arbitrary outer gaps.
 */
package com.piwebmobile.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val THEME_PREFERENCE_AUTO = "auto"

/**
 * Exact 14 theme preference IDs matching upstream `agegr/pi-web/lib/theme.ts`.
 */
enum class AppThemePreference(
    val id: String,
    val isDarkStatic: Boolean?,
) {
    AUTO("auto", null),
    LIGHT("light", false),
    MIST("mist", false),
    LILAC("lilac", false),
    SAND("sand", false),
    ROSE("rose", false),
    DARK("dark", true),
    PINE("pine", true),
    DUSK("dusk", true),
    EMBER("ember", true),
    SLATE("slate", true),
    CONTRAST_LIGHT("contrast-light", false),
    CONTRAST_DARK("contrast-dark", true),
    ZENBURN("zenburn", true),
    ;

    fun resolve(systemInDarkTheme: Boolean): AppThemePreference = when (this) {
        AUTO -> if (systemInDarkTheme) DARK else LIGHT
        else -> this
    }

    companion object {
        val lightRow: List<AppThemePreference> = listOf(LIGHT, MIST, LILAC, SAND, ROSE)
        val darkRow: List<AppThemePreference> = listOf(DARK, PINE, DUSK, EMBER, SLATE)
        val wideRow: List<AppThemePreference> = listOf(CONTRAST_LIGHT, CONTRAST_DARK, ZENBURN)

        fun fromIdOrNull(raw: String?): AppThemePreference? {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty()) return null
            return entries.firstOrNull { it.id.equals(cleaned, ignoreCase = true) }
        }

        fun normalizeId(raw: String?): String = fromIdOrNull(raw)?.id ?: THEME_PREFERENCE_AUTO
    }
}

/**
 * Process-wide reactive theme preference holder (mirrors `AppI18n`) so cold start has zero flash
 * and both host UI and WebTabManager observe theme updates instantaneously.
 */
object AppThemeHolder {
    private val _preference = MutableStateFlow(AppThemePreference.AUTO)
    val preference: StateFlow<AppThemePreference> = _preference.asStateFlow()

    @Volatile
    private var explicitSet: Boolean = false

    fun currentPreference(): AppThemePreference = _preference.value

    fun hasExplicitPreference(): Boolean = explicitSet

    fun setPreference(id: String, markExplicit: Boolean = true) {
        val parsed = AppThemePreference.fromIdOrNull(id) ?: AppThemePreference.AUTO
        if (markExplicit) {
            explicitSet = true
        }
        if (_preference.value != parsed) {
            _preference.value = parsed
        }
    }
}

@Immutable
data class PiWebThemeTokens(
    val id: String,
    val isDark: Boolean,
    val bg: Color,
    val bgSubtle: Color,
    val bgPanel: Color,
    val bgHover: Color,
    val bgSelected: Color,
    val border: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val text: Color,
    val textMuted: Color,
    val textDim: Color,
    val accent: Color,
    val accentContrast: Color,
    val accentSoft: Color,
    val danger: Color,
    val dangerBg: Color,
    val dangerBorder: Color,
    val success: Color,
    val successBg: Color,
    val successBorder: Color,
    val warning: Color,
)

private fun buildTokens(
    id: String,
    isDark: Boolean,
    bg: Color,
    bgPanel: Color,
    bgHover: Color,
    bgSelected: Color,
    border: Color,
    text: Color,
    textMuted: Color,
    textDim: Color,
    accent: Color,
    accentContrast: Color,
    danger: Color = if (isDark) Color(0xFFFF8A8A) else Color(0xFFB71C1C),
    warning: Color = if (isDark) Color(0xFFFBBF24) else Color(0xFF9A4A00),
    success: Color = if (isDark) Color(0xFF4ADE80) else Color(0xFF166534),
): PiWebThemeTokens {
    val bgSubtle = bgPanel.copy(alpha = 0.5f).compositeOver(bg)
    val borderSubtle = border.copy(alpha = if (isDark) 0.32f else 0.42f).compositeOver(bg)
    val borderStrong = border.copy(alpha = if (isDark) 0.65f else 0.75f).compositeOver(bg)
    val accentSoft = accent.copy(alpha = if (isDark) 0.18f else 0.11f).compositeOver(bg)
    val dangerBg = danger.copy(alpha = if (isDark) 0.15f else 0.08f).compositeOver(bg)
    val dangerBorder = danger.copy(alpha = if (isDark) 0.30f else 0.22f).compositeOver(bg)
    val successBg = success.copy(alpha = if (isDark) 0.15f else 0.08f).compositeOver(bg)
    val successBorder = success.copy(alpha = if (isDark) 0.30f else 0.22f).compositeOver(bg)

    return PiWebThemeTokens(
        id = id,
        isDark = isDark,
        bg = bg,
        bgSubtle = bgSubtle,
        bgPanel = bgPanel,
        bgHover = bgHover,
        bgSelected = bgSelected,
        border = border,
        borderSubtle = borderSubtle,
        borderStrong = borderStrong,
        text = text,
        textMuted = textMuted,
        textDim = textDim,
        accent = accent,
        accentContrast = accentContrast,
        accentSoft = accentSoft,
        danger = danger,
        dangerBg = dangerBg,
        dangerBorder = dangerBorder,
        success = success,
        successBg = successBg,
        successBorder = successBorder,
        warning = warning,
    )
}

/**
 * Exact color tokens ported verbatim from upstream `agegr/pi-web/app/globals.css`.
 */
object PiWebPalettes {
    val Light = buildTokens(
        id = "light",
        isDark = false,
        bg = Color(0xFFFFFFFF),
        bgPanel = Color(0xFFF5F5F5),
        bgHover = Color(0xFFEEEEEE),
        bgSelected = Color(0xFFE8E8E8),
        border = Color(0xFFE0E0E0),
        text = Color(0xFF1A1A1A),
        textMuted = Color(0xFF515C6B),
        textDim = Color(0xFF5E6673),
        accent = Color(0xFF245BCE),
        accentContrast = Color(0xFFFFFFFF),
    )

    val Dark = buildTokens(
        id = "dark",
        isDark = true,
        bg = Color(0xFF1A1A1A),
        bgPanel = Color(0xFF242424),
        bgHover = Color(0xFF2E2E2E),
        bgSelected = Color(0xFF383838),
        border = Color(0xFF454545),
        text = Color(0xFFE8E8E8),
        textMuted = Color(0xFFB7B7B7),
        textDim = Color(0xFFA4A4A4),
        accent = Color(0xFFA4C2F4),
        accentContrast = Color(0xFF182234),
    )

    val Mist = buildTokens(
        id = "mist",
        isDark = false,
        bg = Color(0xFFF4F8F7),
        bgPanel = Color(0xFFE9F0EE),
        bgHover = Color(0xFFE0EAE7),
        bgSelected = Color(0xFFD7E4DF),
        border = Color(0xFFAFC4BA),
        text = Color(0xFF202E2B),
        textMuted = Color(0xFF455F56),
        textDim = Color(0xFF52685F),
        accent = Color(0xFF1E6559),
        accentContrast = Color(0xFFFFFFFF),
    )

    val Lilac = buildTokens(
        id = "lilac",
        isDark = false,
        bg = Color(0xFFF8F6FC),
        bgPanel = Color(0xFFEFEBF6),
        bgHover = Color(0xFFE8E2F2),
        bgSelected = Color(0xFFE0D8ED),
        border = Color(0xFFC4B8D8),
        text = Color(0xFF2B2635),
        textMuted = Color(0xFF574D68),
        textDim = Color(0xFF625873),
        accent = Color(0xFF6A43A8),
        accentContrast = Color(0xFFFFFFFF),
    )

    val Sand = buildTokens(
        id = "sand",
        isDark = false,
        bg = Color(0xFFFAF6EE),
        bgPanel = Color(0xFFF1EBDF),
        bgHover = Color(0xFFEBE3D4),
        bgSelected = Color(0xFFE4DAC8),
        border = Color(0xFFCDBFA6),
        text = Color(0xFF2E2A22),
        textMuted = Color(0xFF5C5243),
        textDim = Color(0xFF665B4B),
        accent = Color(0xFF7A4F10),
        accentContrast = Color(0xFFFFFFFF),
    )

    val Rose = buildTokens(
        id = "rose",
        isDark = false,
        bg = Color(0xFFFCF7F8),
        bgPanel = Color(0xFFF3EDEF),
        bgHover = Color(0xFFEEE3E7),
        bgSelected = Color(0xFFE8DCE1),
        border = Color(0xFFCDB5BF),
        text = Color(0xFF34282E),
        textMuted = Color(0xFF65505A),
        textDim = Color(0xFF705B65),
        accent = Color(0xFF914360),
        accentContrast = Color(0xFFFFFFFF),
    )

    val Pine = buildTokens(
        id = "pine",
        isDark = true,
        bg = Color(0xFF19201F),
        bgPanel = Color(0xFF212B28),
        bgHover = Color(0xFF2B3632),
        bgSelected = Color(0xFF35433C),
        border = Color(0xFF4A5F52),
        text = Color(0xFFE6EDE8),
        textMuted = Color(0xFFC3D0C6),
        textDim = Color(0xFFAFC2B5),
        accent = Color(0xFFACCCB7),
        accentContrast = Color(0xFF182B20),
    )

    val Dusk = buildTokens(
        id = "dusk",
        isDark = true,
        bg = Color(0xFF1E1A24),
        bgPanel = Color(0xFF26212E),
        bgHover = Color(0xFF302A39),
        bgSelected = Color(0xFF3A3345),
        border = Color(0xFF54496A),
        text = Color(0xFFEBE6F0),
        textMuted = Color(0xFFC9C0D4),
        textDim = Color(0xFFB5ABC3),
        accent = Color(0xFFCDB4F0),
        accentContrast = Color(0xFF261A38),
    )

    val Ember = buildTokens(
        id = "ember",
        isDark = true,
        bg = Color(0xFF1F1A16),
        bgPanel = Color(0xFF28211C),
        bgHover = Color(0xFF322A23),
        bgSelected = Color(0xFF3D332B),
        border = Color(0xFF5A4A3D),
        text = Color(0xFFEDE4DA),
        textMuted = Color(0xFFCFC0B0),
        textDim = Color(0xFFBBA996),
        accent = Color(0xFFE8B27A),
        accentContrast = Color(0xFF2B1A0C),
    )

    val Slate = buildTokens(
        id = "slate",
        isDark = true,
        bg = Color(0xFF161B26),
        bgPanel = Color(0xFF1D2331),
        bgHover = Color(0xFF262D3D),
        bgSelected = Color(0xFF2F3749),
        border = Color(0xFF435069),
        text = Color(0xFFE3E8F2),
        textMuted = Color(0xFFBCC5D6),
        textDim = Color(0xFFA7B1C5),
        accent = Color(0xFF8CCFE0),
        accentContrast = Color(0xFF0F2229),
    )

    val ContrastLight = buildTokens(
        id = "contrast-light",
        isDark = false,
        bg = Color(0xFFFFFFFF),
        bgPanel = Color(0xFFF3F3F3),
        bgHover = Color(0xFFE6E6E6),
        bgSelected = Color(0xFFD9D9D9),
        border = Color(0xFF5C5C5C),
        text = Color(0xFF000000),
        textMuted = Color(0xFF1F1F1F),
        textDim = Color(0xFF2E2E2E),
        accent = Color(0xFF0034A0),
        accentContrast = Color(0xFFFFFFFF),
    )

    val ContrastDark = buildTokens(
        id = "contrast-dark",
        isDark = true,
        bg = Color(0xFF000000),
        bgPanel = Color(0xFF0F0F0F),
        bgHover = Color(0xFF1F1F1F),
        bgSelected = Color(0xFF2E2E2E),
        border = Color(0xFFA3A3A3),
        text = Color(0xFFFFFFFF),
        textMuted = Color(0xFFEBEBEB),
        textDim = Color(0xFFD6D6D6),
        accent = Color(0xFFFFD60A),
        accentContrast = Color(0xFF000000),
    )

    val Zenburn = buildTokens(
        id = "zenburn",
        isDark = true,
        bg = Color(0xFF3F3F3F),
        bgPanel = Color(0xFF383838),
        bgHover = Color(0xFF474747),
        bgSelected = Color(0xFF4F4F4F),
        border = Color(0xFF6F6F6F),
        text = Color(0xFFDCDCCC),
        textMuted = Color(0xFFCFCFBF),
        textDim = Color(0xFFC6C6B6),
        accent = Color(0xFFF0DFAF),
        accentContrast = Color(0xFF3F3F3F),
        danger = Color(0xFFECB3B3),
        warning = Color(0xFFDFAF8F),
        success = Color(0xFFAFD8AF),
    )

    fun tokensFor(preference: AppThemePreference, systemInDarkTheme: Boolean): PiWebThemeTokens =
        when (preference.resolve(systemInDarkTheme)) {
            AppThemePreference.LIGHT -> Light
            AppThemePreference.DARK -> Dark
            AppThemePreference.MIST -> Mist
            AppThemePreference.LILAC -> Lilac
            AppThemePreference.SAND -> Sand
            AppThemePreference.ROSE -> Rose
            AppThemePreference.PINE -> Pine
            AppThemePreference.DUSK -> Dusk
            AppThemePreference.EMBER -> Ember
            AppThemePreference.SLATE -> Slate
            AppThemePreference.CONTRAST_LIGHT -> ContrastLight
            AppThemePreference.CONTRAST_DARK -> ContrastDark
            AppThemePreference.ZENBURN -> Zenburn
            AppThemePreference.AUTO -> if (systemInDarkTheme) Dark else Light
        }
}

val LocalPiWebPalette = staticCompositionLocalOf { PiWebPalettes.Light }

/**
 * Dynamic Composable accessor delegating to [LocalPiWebPalette] so every screen automatically
 * repaints when the active theme template changes.
 */
object PiWebPalette {
    val current: PiWebThemeTokens
        @Composable get() = LocalPiWebPalette.current

    val Bg: Color
        @Composable get() = LocalPiWebPalette.current.bg
    val BgSubtle: Color
        @Composable get() = LocalPiWebPalette.current.bgSubtle
    val BgPanel: Color
        @Composable get() = LocalPiWebPalette.current.bgPanel
    val BgHover: Color
        @Composable get() = LocalPiWebPalette.current.bgHover
    val BgSelected: Color
        @Composable get() = LocalPiWebPalette.current.bgSelected
    val Border: Color
        @Composable get() = LocalPiWebPalette.current.border
    val BorderSubtle: Color
        @Composable get() = LocalPiWebPalette.current.borderSubtle
    val BorderStrong: Color
        @Composable get() = LocalPiWebPalette.current.borderStrong

    val Text: Color
        @Composable get() = LocalPiWebPalette.current.text
    val TextMuted: Color
        @Composable get() = LocalPiWebPalette.current.textMuted
    val TextDim: Color
        @Composable get() = LocalPiWebPalette.current.textDim

    val Accent: Color
        @Composable get() = LocalPiWebPalette.current.accent
    val AccentContrast: Color
        @Composable get() = LocalPiWebPalette.current.accentContrast
    val AccentSoft: Color
        @Composable get() = LocalPiWebPalette.current.accentSoft

    val Danger: Color
        @Composable get() = LocalPiWebPalette.current.danger
    val DangerBg: Color
        @Composable get() = LocalPiWebPalette.current.dangerBg
    val DangerBorder: Color
        @Composable get() = LocalPiWebPalette.current.dangerBorder
    val Success: Color
        @Composable get() = LocalPiWebPalette.current.success
    val SuccessBg: Color
        @Composable get() = LocalPiWebPalette.current.successBg
    val SuccessBorder: Color
        @Composable get() = LocalPiWebPalette.current.successBorder
    val Warning: Color
        @Composable get() = LocalPiWebPalette.current.warning
}

/**
 * Strictly sharp 90-degree corners across all Material 3 shape slots.
 * Note: Material 3 [Shapes] requires [CornerBasedShape] (not generic [Shape]),
 * so zero-radius [RoundedCornerShape] is used for the theme scale while [RectangleShape]
 * is exposed for component `shape =` parameters.
 */
val PiWebSharpShape = RectangleShape
private val PiWebZeroCornerShape = RoundedCornerShape(0.dp)

private val PiWebShapes = Shapes(
    extraSmall = PiWebZeroCornerShape,
    small = PiWebZeroCornerShape,
    medium = PiWebZeroCornerShape,
    large = PiWebZeroCornerShape,
    extraLarge = PiWebZeroCornerShape,
    largeIncreased = PiWebZeroCornerShape,
    extraLargeIncreased = PiWebZeroCornerShape,
    extraExtraLarge = PiWebZeroCornerShape,
)

private fun PiWebThemeTokens.toMaterialColorScheme() = if (isDark) {
    darkColorScheme(
        primary = accent,
        onPrimary = accentContrast,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = text,
        onSecondary = bg,
        secondaryContainer = bgPanel,
        onSecondaryContainer = text,
        tertiary = textMuted,
        onTertiary = bg,
        tertiaryContainer = bgPanel,
        onTertiaryContainer = text,
        background = bg,
        onBackground = text,
        surface = bg,
        onSurface = text,
        surfaceVariant = bgPanel,
        onSurfaceVariant = textMuted,
        surfaceContainerLowest = bg,
        surfaceContainerLow = bgSubtle,
        surfaceContainer = bgPanel,
        surfaceContainerHigh = bgHover,
        surfaceContainerHighest = bgSelected,
        outline = borderSubtle,
        outlineVariant = borderSubtle,
        error = danger,
        onError = bg,
        errorContainer = dangerBg,
        onErrorContainer = danger,
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = accentContrast,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = text,
        onSecondary = bg,
        secondaryContainer = bgPanel,
        onSecondaryContainer = text,
        tertiary = textMuted,
        onTertiary = bg,
        tertiaryContainer = bgPanel,
        onTertiaryContainer = text,
        background = bg,
        onBackground = text,
        surface = bg,
        onSurface = text,
        surfaceVariant = bgPanel,
        onSurfaceVariant = textMuted,
        surfaceContainerLowest = bg,
        surfaceContainerLow = bgSubtle,
        surfaceContainer = bgPanel,
        surfaceContainerHigh = bgHover,
        surfaceContainerHighest = bgSelected,
        outline = borderSubtle,
        outlineVariant = borderSubtle,
        error = danger,
        onError = Color.White,
        errorContainer = dangerBg,
        onErrorContainer = danger,
    )
}

@Composable
fun piWebCardColors(containerColor: Color = PiWebPalette.Bg): CardColors =
    CardDefaults.cardColors(
        containerColor = containerColor,
        contentColor = PiWebPalette.Text,
    )

@Composable
fun piWebCardBorder(color: Color = PiWebPalette.BorderSubtle): BorderStroke =
    BorderStroke(0.5.dp, color)

/**
 * Borderless flat tonal button colors replacing heavy-bordered OutlinedButton,
 * matching upstream Pi-Web's quiet surface-filled secondary controls.
 */
@Composable
fun piWebSecondaryButtonColors(): ButtonColors =
    ButtonDefaults.buttonColors(
        containerColor = PiWebPalette.BgPanel,
        contentColor = PiWebPalette.Text,
        disabledContainerColor = PiWebPalette.BgSubtle,
        disabledContentColor = PiWebPalette.TextDim,
    )

/**
 * Near-borderless flat input field colors matching upstream Pi-Web's quiet text inputs.
 */
@Composable
fun piWebTextFieldColors(): TextFieldColors =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = PiWebPalette.BgPanel,
        unfocusedContainerColor = PiWebPalette.BgPanel,
        disabledContainerColor = PiWebPalette.BgSubtle,
        focusedBorderColor = PiWebPalette.Accent,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        focusedTextColor = PiWebPalette.Text,
        unfocusedTextColor = PiWebPalette.Text,
        focusedLabelColor = PiWebPalette.Accent,
        unfocusedLabelColor = PiWebPalette.TextMuted,
        cursorColor = PiWebPalette.Accent,
    )

/**
 * Full-bleed sharp-cornered borderless top header bar matching upstream Pi-Web.
 */
@Composable
fun PiWebPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(PiWebPalette.BgPanel),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (navigationIcon != null) 4.dp else 16.dp,
                    end = if (actions != null) 4.dp else 16.dp,
                    top = 10.dp,
                    bottom = 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (navigationIcon != null) {
                navigationIcon()
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = PiWebPalette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (actions != null) {
                actions()
            }
        }
    }
}

/**
 * Edge-to-edge borderless flat section aligned with upstream Pi-Web's `.settings-general-section`
 * (clean canvas rhythm without prominent divider lines or outer card boxes).
 */
@Composable
fun PiWebSection(
    modifier: Modifier = Modifier,
    containerColor: Color = PiWebPalette.Bg,
    dividerColor: Color = PiWebPalette.BorderSubtle,
    showBottomDivider: Boolean = false,
    contentSpacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(contentSpacing),
            content = content,
        )
        if (showBottomDivider) {
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }
    }
}

@Composable
fun PiWebMobileTheme(
    themePreference: AppThemePreference = AppThemePreference.AUTO,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val tokens = PiWebPalettes.tokensFor(themePreference, systemDark)

    CompositionLocalProvider(
        LocalPiWebPalette provides tokens,
    ) {
        MaterialTheme(
            colorScheme = tokens.toMaterialColorScheme(),
            shapes = PiWebShapes,
            content = content,
        )
    }
}
