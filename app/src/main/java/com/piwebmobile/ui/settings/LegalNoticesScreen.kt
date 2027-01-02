// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * GPLv3 Appropriate Legal Notices screen (GNU GPL v3.0 Sections 0 & 5(d)).
 *
 * Prominently displays:
 * 1. Copyright notice for Pi-Web Mobile.
 * 2. Express no-warranty disclaimer and redistribution rights under GNU GPL v3.0 only.
 * 3. Corresponding Source location (GitHub repository URL, copyable & openable).
 * 4. Built-in offline full text of GNU General Public License v3.0 (`assets/legal/GPL-3.0.txt`)
 *    and complete Third-Party Open-Source Notices (`assets/legal/THIRD_PARTY_NOTICES.txt`).
 *
 * Styled with sharp 90-degree corners, borderless flat sections, and full 14-theme & 7-locale support.
 */
package com.piwebmobile.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.BuildConfig
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.theme.PiWebPageHeader
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSection
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebSecondaryButtonColors
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val LEGAL_SOURCE_REPO_URL = "https://github.com/successor-to-capitalism/pi-web-mobile"
private const val GPL3_ASSET_PATH = "legal/GPL-3.0.txt"
private const val ADDITIONAL_TERMS_ASSET_PATH = "legal/ADDITIONAL_TERMS.txt"
private const val THIRD_PARTY_ASSET_PATH = "legal/THIRD_PARTY_NOTICES.txt"
private const val APACHE2_ASSET_PATH = "legal/APACHE-2.0.txt"
private const val MPL2_ASSET_PATH = "legal/MPL-2.0.txt"
private const val LGPL3_ASSET_PATH = "legal/LGPL-3.0.txt"

private enum class LegalFullTextDoc {
    NONE,
    GPL3,
    ADDITIONAL_TERMS,
    THIRD_PARTY,
    APACHE2,
    MPL2,
    LGPL3,
}

@Composable
fun LegalNoticesScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    var activeDoc by rememberSaveable { mutableStateOf(LegalFullTextDoc.NONE) }
    var docContent by remember { mutableStateOf("") }

    BackHandler {
        if (activeDoc != LegalFullTextDoc.NONE) {
            activeDoc = LegalFullTextDoc.NONE
        } else {
            onBack()
        }
    }

    LaunchedEffect(activeDoc) {
        if (activeDoc == LegalFullTextDoc.NONE) {
            docContent = ""
            return@LaunchedEffect
        }
        val assetPath = when (activeDoc) {
            LegalFullTextDoc.GPL3 -> GPL3_ASSET_PATH
            LegalFullTextDoc.ADDITIONAL_TERMS -> ADDITIONAL_TERMS_ASSET_PATH
            LegalFullTextDoc.THIRD_PARTY -> THIRD_PARTY_ASSET_PATH
            LegalFullTextDoc.APACHE2 -> APACHE2_ASSET_PATH
            LegalFullTextDoc.MPL2 -> MPL2_ASSET_PATH
            LegalFullTextDoc.LGPL3 -> LGPL3_ASSET_PATH
            LegalFullTextDoc.NONE -> return@LaunchedEffect
        }
        docContent = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetPath).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            }.getOrDefault("")
        }
    }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, AppI18n.strings().copiedToClipboard, Toast.LENGTH_SHORT).show()
    }

    fun openUrl(url: String) {
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
        if (!opened) {
            copyText("Source URL", url)
        }
    }

    if (activeDoc != LegalFullTextDoc.NONE) {
        val docTitle = when (activeDoc) {
            LegalFullTextDoc.GPL3 -> s.legalViewGplFullTextBtn
            LegalFullTextDoc.ADDITIONAL_TERMS -> s.legalViewAdditionalTermsBtn
            LegalFullTextDoc.THIRD_PARTY -> s.legalViewThirdPartyBtn
            LegalFullTextDoc.APACHE2 -> "Apache License 2.0"
            LegalFullTextDoc.MPL2 -> "Mozilla Public License 2.0"
            LegalFullTextDoc.LGPL3 -> "GNU LGPL v3.0"
            LegalFullTextDoc.NONE -> s.legalScreenTitle
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PiWebPalette.Bg),
        ) {
            PiWebPageHeader(
                title = docTitle,
                navigationIcon = {
                    IconButton(onClick = { activeDoc = LegalFullTextDoc.NONE }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = s.cdBackToSettings,
                            tint = PiWebPalette.Text,
                        )
                    }
                },
            )
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = docContent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = PiWebPalette.Text,
                    )
                    Spacer(modifier = Modifier.height(64.dp))
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PiWebPalette.Bg),
    ) {
        PiWebPageHeader(
            title = s.legalScreenTitle,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = s.cdBackToSettings,
                        tint = PiWebPalette.Text,
                    )
                }
            },
        )

        SelectionContainer(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                // 1. Appropriate Legal Notices (GPLv3 §0 & §5(d) required statement)
                PiWebSection(contentSpacing = 8.dp) {
                    Text(
                        text = fmt(s.legalAppVersionFmt, "version" to BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = PiWebPalette.Text,
                    )
                    Text(
                        text = s.legalCopyrightLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PiWebPalette.Text,
                    )
                    Text(
                        text = s.legalLicenseGrantSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Surface(
                        color = PiWebPalette.BgPanel,
                        contentColor = PiWebPalette.Text,
                        shape = PiWebSharpShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = s.legalNoWarrantyNotice,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                // 2. GPLv3 Section 7(b) & 7(c) Additional Terms
                PiWebSection(containerColor = PiWebPalette.BgSubtle, contentSpacing = 8.dp) {
                    Text(
                        text = s.legalAdditionalTermsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = PiWebPalette.Text,
                    )
                    Text(
                        text = s.legalAdditionalTermsSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Button(
                        shape = PiWebSharpShape,
                        colors = piWebSecondaryButtonColors(),
                        onClick = { activeDoc = LegalFullTextDoc.ADDITIONAL_TERMS },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(s.legalViewAdditionalTermsBtn)
                    }
                }

                // 3. License Text & Third-Party Notices (Offline full copies inside APK)
                PiWebSection(contentSpacing = 8.dp) {
                    Text(
                        text = s.legalLicenseTextsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = PiWebPalette.Text,
                    )
                    Text(
                        text = s.legalLicenseTextsDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Button(
                        shape = PiWebSharpShape,
                        onClick = { activeDoc = LegalFullTextDoc.GPL3 },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(s.legalViewGplFullTextBtn)
                    }
                    Button(
                        shape = PiWebSharpShape,
                        colors = piWebSecondaryButtonColors(),
                        onClick = { activeDoc = LegalFullTextDoc.THIRD_PARTY },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(s.legalViewThirdPartyBtn)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { activeDoc = LegalFullTextDoc.APACHE2 },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Apache-2.0")
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { activeDoc = LegalFullTextDoc.MPL2 },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("MPL-2.0")
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { activeDoc = LegalFullTextDoc.LGPL3 },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("LGPL-3.0")
                        }
                    }
                }

                // 3. Corresponding Source (GPLv3 §6(d))
                PiWebSection(
                    containerColor = PiWebPalette.BgSubtle,
                    showBottomDivider = false,
                    contentSpacing = 8.dp,
                ) {
                    Text(
                        text = s.legalSourceCodeTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = PiWebPalette.Text,
                    )
                    Text(
                        text = s.legalSourceCodeDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Surface(
                        color = PiWebPalette.BgPanel,
                        contentColor = PiWebPalette.Text,
                        shape = PiWebSharpShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = LEGAL_SOURCE_REPO_URL,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            shape = PiWebSharpShape,
                            onClick = { openUrl(LEGAL_SOURCE_REPO_URL) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.legalOpenSourceUrlBtn)
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { copyText("Pi-Web Mobile Source", LEGAL_SOURCE_REPO_URL) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.legalCopySourceUrlBtn)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(64.dp))
            }
        }
    }
}
