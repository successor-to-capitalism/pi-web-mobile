/**
 * Reusable language switcher card shared by [BootWizardScreen] and [SettingsScreen].
 *
 * Offers "Follow System" (auto-detecting system language and falling back to English if unsupported)
 * plus the exact 7 languages supported by upstream `agegr/pi-web`.
 */
package com.piwebmobile.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.i18n.AppLocale
import com.piwebmobile.i18n.LANGUAGE_TAG_AUTO
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.piWebCardBorder
import com.piwebmobile.ui.theme.piWebCardColors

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

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = piWebCardColors(),
        border = piWebCardBorder(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(strings.languageCardTitle, style = MaterialTheme.typography.titleMedium)
            Text(
                text = strings.languageCardDesc,
                style = MaterialTheme.typography.bodySmall,
                color = PiWebPalette.TextMuted,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val autoLabel = fmt(
                    strings.languageCurrentSystemFmt,
                    "lang" to systemResolved.nativeLabel,
                )
                LanguageOptionChip(
                    label = autoLabel,
                    selected = normalizedSelected == LANGUAGE_TAG_AUTO,
                    onClick = { onSelectLanguageTag(LANGUAGE_TAG_AUTO) },
                )

                AppLocale.ordered.forEach { locale ->
                    LanguageOptionChip(
                        label = locale.nativeLabel,
                        selected = normalizedSelected == locale.tag,
                        onClick = { onSelectLanguageTag(locale.tag) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) PiWebPalette.Accent.copy(alpha = 0.1f) else PiWebPalette.BgPanel,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) PiWebPalette.Accent.copy(alpha = 0.55f) else PiWebPalette.Border,
        ),
        shadowElevation = 0.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
}
