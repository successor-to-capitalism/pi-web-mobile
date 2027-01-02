// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Reusable language switcher section shared by [BootWizardScreen] and [SettingsScreen].
 *
 * Offers "Follow System" (auto-detecting system language and falling back to English if unsupported)
 * plus the exact 7 languages supported by upstream `agegr/pi-web`, styled with borderless flat
 * sharp-cornered tiles and zero gaps.
 */
package com.piwebmobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.i18n.AppLocale
import com.piwebmobile.i18n.LANGUAGE_TAG_AUTO
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSection
import com.piwebmobile.ui.theme.PiWebSharpShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguageSelectorCard(
    selectedLanguageTag: String,
    onSelectLanguageTag: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val systemResolved = remember { AppLocale.resolveSystemLocale() }
    val normalizedSelected = AppLocale.fromTagOrNull(selectedLanguageTag)?.tag ?: LANGUAGE_TAG_AUTO

    PiWebSection(modifier = modifier) {
        Text(
            text = strings.languageCardTitle,
            style = MaterialTheme.typography.titleMedium,
            color = PiWebPalette.Text,
        )
        Text(
            text = strings.languageCardDesc,
            style = MaterialTheme.typography.bodySmall,
            color = PiWebPalette.TextMuted,
        )

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(PiWebPalette.BgPanel, PiWebSharpShape),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            val autoLabel = fmt(
                strings.languageCurrentSystemFmt,
                "lang" to systemResolved.nativeLabel,
            )
            LanguageOptionTile(
                label = autoLabel,
                selected = normalizedSelected == LANGUAGE_TAG_AUTO,
                onClick = { onSelectLanguageTag(LANGUAGE_TAG_AUTO) },
            )

            AppLocale.ordered.forEach { locale ->
                LanguageOptionTile(
                    label = locale.nativeLabel,
                    selected = normalizedSelected == locale.tag,
                    onClick = { onSelectLanguageTag(locale.tag) },
                )
            }
        }
    }
}

@Composable
private fun LanguageOptionTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .background(
                color = if (selected) PiWebPalette.AccentSoft else PiWebPalette.BgPanel,
                shape = PiWebSharpShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) PiWebPalette.Accent else PiWebPalette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
