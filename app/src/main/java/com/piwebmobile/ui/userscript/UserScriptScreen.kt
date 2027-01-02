// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Standalone single-userscript editor page accessible from the floating actions menu.
 *
 * Features:
 * - One fixed-size, large (~70% screen height) scrollable monospace editor with generous outer margins.
 * - Auto-saves on every edit (persists across restarts) and syncs immediately to GeckoView.
 * - One-tap "Restore Default" with secondary confirmation dialog, loading the read-only developer
 *   template from `assets/userscript/default-user-script.js`.
 */
package com.piwebmobile.ui.userscript

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.ui.theme.PiWebPageHeader
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebSecondaryButtonColors
import com.piwebmobile.ui.theme.piWebTextFieldColors

@Composable
fun UserScriptScreen(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scriptText by container.userScriptManager.scriptContent.collectAsState()
    var showResetDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            container.userScriptManager.flushSave()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PiWebPalette.Bg)
            .imePadding(),
    ) {
        PiWebPageHeader(title = s.userScriptTitle)

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            val editorHeight = (maxHeight * 0.70f).coerceAtLeast(180.dp)

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Top,
            ) {
                OutlinedTextField(
                    value = scriptText,
                    onValueChange = { next ->
                        container.userScriptManager.updateScript(next)
                        container.geckoRuntimeHolder.syncUserScript(next)
                    },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = PiWebPalette.Text,
                    ),
                    placeholder = {
                        Text(
                            text = s.userScriptPlaceholder,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = PiWebPalette.TextDim,
                        )
                    },
                    singleLine = false,
                    shape = PiWebSharpShape,
                    colors = piWebTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(editorHeight),
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = s.userScriptAutoSavedHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        shape = PiWebSharpShape,
                        colors = piWebSecondaryButtonColors(),
                        onClick = { showResetDialog = true },
                    ) {
                        Text(s.userScriptResetDefaultBtn)
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            shape = PiWebSharpShape,
            containerColor = PiWebPalette.Bg,
            title = { Text(s.userScriptResetDialogTitle, color = PiWebPalette.Text) },
            text = { Text(s.userScriptResetDialogText, color = PiWebPalette.TextMuted) },
            confirmButton = {
                TextButton(
                    shape = PiWebSharpShape,
                    onClick = {
                        showResetDialog = false
                        val restored = container.userScriptManager.resetToDefault()
                        container.geckoRuntimeHolder.syncUserScript(restored)
                        Toast.makeText(
                            context,
                            AppI18n.strings().userScriptResetDoneToast,
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) {
                    Text(s.confirm)
                }
            },
            dismissButton = {
                TextButton(shape = PiWebSharpShape, onClick = { showResetDialog = false }) {
                    Text(s.cancel)
                }
            },
        )
    }
}
