// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Appearance / Theme template selector aligned 1:1 with upstream `agegr/pi-web` Settings > General.
 *
 * Near-borderless sharp-cornered 4-row swatch block with zero gaps:
 * - Row 1: Follow System (`auto`) with light + dark preview chips
 * - Row 2: 5 light palettes (`light`, `mist`, `lilac`, `sand`, `rose`)
 * - Row 3: 5 dark palettes (`dark`, `pine`, `dusk`, `ember`, `slate`) aligned by hue beneath light row
 * - Row 4: 3 specialized wide palettes (`contrast-light`, `contrast-dark`, `zenburn`)
 */
package com.piwebmobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.i18n.AppStrings
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.ui.theme.AppThemePreference
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebPalettes
import com.piwebmobile.ui.theme.PiWebSection
import com.piwebmobile.ui.theme.PiWebSharpShape

@Composable
fun ThemeSelectorSection(
    selectedPreference: AppThemePreference,
    onSelectPreference: (AppThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalAppStrings.current

    PiWebSection(modifier = modifier) {
        Text(
            text = s.themeCardTitle,
            style = MaterialTheme.typography.titleMedium,
            color = PiWebPalette.Text,
        )
        Text(
            text = s.themeCardDesc,
            style = MaterialTheme.typography.bodySmall,
            color = PiWebPalette.TextMuted,
        )

        // Seamless borderless 4-row swatch block matching upstream Pi-Web
        Column(modifier = Modifier.fillMaxWidth()) {
            // Row 1: Follow System
            SystemThemeSwatchRow(
                label = s.themeSystem,
                selected = selectedPreference == AppThemePreference.AUTO,
                onClick = { onSelectPreference(AppThemePreference.AUTO) },
            )

            // Row 2: 5 Light Themes
            ThemeSwatchRow(
                items = AppThemePreference.lightRow,
                selectedPreference = selectedPreference,
                wideLabels = false,
                strings = s,
                onSelect = onSelectPreference,
            )

            // Row 3: 5 Dark Themes (hue-aligned under light themes)
            ThemeSwatchRow(
                items = AppThemePreference.darkRow,
                selectedPreference = selectedPreference,
                wideLabels = false,
                strings = s,
                onSelect = onSelectPreference,
            )

            // Row 4: High-Contrast Pair + Zenburn
            ThemeSwatchRow(
                items = AppThemePreference.wideRow,
                selectedPreference = selectedPreference,
                wideLabels = true,
                strings = s,
                onSelect = onSelectPreference,
            )
        }
    }
}

@Composable
private fun SystemThemeSwatchRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val activeAccent = PiWebPalette.Accent
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(if (selected) PiWebPalette.AccentSoft else PiWebPalette.BgPanel, PiWebSharpShape)
            .then(
                if (selected) {
                    Modifier.border(1.5.dp, activeAccent, PiWebSharpShape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(PiWebPalettes.Light.bg, PiWebSharpShape),
            )
            Spacer(modifier = Modifier.width(3.dp))
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(PiWebPalettes.Dark.bg, PiWebSharpShape),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) activeAccent else PiWebPalette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ThemeSwatchRow(
    items: List<AppThemePreference>,
    selectedPreference: AppThemePreference,
    wideLabels: Boolean,
    strings: AppStrings,
    onSelect: (AppThemePreference) -> Unit,
) {
    val activeRingColor = PiWebPalette.Accent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
    ) {
        items.forEach { pref ->
            val palette = PiWebPalettes.tokensFor(pref, systemInDarkTheme = false)
            val selected = selectedPreference == pref
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(palette.bg, PiWebSharpShape)
                    .then(
                        if (selected) {
                            Modifier.border(1.5.dp, activeRingColor, PiWebSharpShape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(pref) }
                    .padding(horizontal = if (wideLabels) 4.dp else 2.dp),
            ) {
                Text(
                    text = themeLabel(pref, strings),
                    fontSize = if (wideLabels) 11.sp else 12.sp,
                    lineHeight = if (wideLabels) 13.sp else 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    textAlign = TextAlign.Center,
                    maxLines = if (wideLabels) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun themeLabel(pref: AppThemePreference, s: AppStrings): String = when (pref) {
    AppThemePreference.AUTO -> s.themeSystem
    AppThemePreference.LIGHT -> s.themeLight
    AppThemePreference.MIST -> s.themeMist
    AppThemePreference.LILAC -> s.themeLilac
    AppThemePreference.SAND -> s.themeSand
    AppThemePreference.ROSE -> s.themeRose
    AppThemePreference.DARK -> s.themeDark
    AppThemePreference.PINE -> s.themePine
    AppThemePreference.DUSK -> s.themeDusk
    AppThemePreference.EMBER -> s.themeEmber
    AppThemePreference.SLATE -> s.themeSlate
    AppThemePreference.CONTRAST_LIGHT -> s.themeContrastLight
    AppThemePreference.CONTRAST_DARK -> s.themeContrastDark
    AppThemePreference.ZENBURN -> s.themeZenburn
}
