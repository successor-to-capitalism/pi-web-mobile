/**
 * Keep-Alive Center screen combining non-root Doze/WakeLock/autostart controls,
 * Path A (zero-`su` copyable script + Thanox/Scene/NoActive/Hail guide), Path B (optional one-time `su`
 * with immediate revocation guide), and a red/green persistent-root risk indicator.
 */
package com.piwebmobile.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.engine.OneTimeRootApplyResult
import com.piwebmobile.engine.RootAuditState
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.piWebCardBorder
import com.piwebmobile.ui.theme.piWebCardColors
import kotlinx.coroutines.launch

@Composable
fun KeepAliveCenterScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val helper = container.keepAliveHelper
    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val rootAudit by helper.rootAudit.collectAsState()

    var ignoringBattery by remember { mutableStateOf(helper.isIgnoringBatteryOptimizations()) }
    var isAuditing by remember { mutableStateOf(false) }
    var isApplyingPathB by remember { mutableStateOf(false) }
    var showPathBConfirmDialog by remember { mutableStateOf(false) }
    var pathBResult by remember { mutableStateOf<OneTimeRootApplyResult?>(null) }

    val pathAScript = remember(helper.packageName) { helper.buildPathAShellScript() }

    LaunchedEffect(Unit) {
        ignoringBattery = helper.isIgnoringBatteryOptimizations()
        isAuditing = true
        helper.auditPersistentRootGrant()
        isAuditing = false
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, AppI18n.strings().keepAliveCopiedScriptToast, Toast.LENGTH_SHORT).show()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = PiWebPalette.Bg, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.cdBackToSettings)
                    }
                    Text(
                        text = s.keepAliveHeaderTitle,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                HorizontalDivider(color = PiWebPalette.Border)
            }
        }

        SelectionContainer(
            modifier = Modifier.weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. Persistent Root Risk Traffic Light Card
                val isDanger = rootAudit.state == RootAuditState.PERSISTENT_ROOT_DETECTED
                val auditContainerColor = when (rootAudit.state) {
                    RootAuditState.PERSISTENT_ROOT_DETECTED -> PiWebPalette.DangerBg
                    RootAuditState.SAFE_NO_ROOT -> PiWebPalette.SuccessBg
                    RootAuditState.UNCHECKED -> PiWebPalette.BgPanel
                }
                val auditContentColor = when (rootAudit.state) {
                    RootAuditState.PERSISTENT_ROOT_DETECTED -> PiWebPalette.Danger
                    RootAuditState.SAFE_NO_ROOT -> PiWebPalette.Success
                    RootAuditState.UNCHECKED -> PiWebPalette.Text
                }
                val auditBorderColor = when (rootAudit.state) {
                    RootAuditState.PERSISTENT_ROOT_DETECTED -> PiWebPalette.DangerBorder
                    RootAuditState.SAFE_NO_ROOT -> PiWebPalette.SuccessBorder
                    RootAuditState.UNCHECKED -> PiWebPalette.Border
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = auditContainerColor,
                        contentColor = auditContentColor,
                    ),
                    border = piWebCardBorder(auditBorderColor),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (isDanger) Icons.Default.Warning else Icons.Default.Security,
                                contentDescription = null,
                            )
                            Text(
                                text = when (rootAudit.state) {
                                    RootAuditState.PERSISTENT_ROOT_DETECTED -> s.keepAliveAuditDangerTitle
                                    RootAuditState.SAFE_NO_ROOT -> s.keepAliveAuditSafeTitle
                                    RootAuditState.UNCHECKED -> s.keepAliveAuditCheckingTitle
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(rootAudit.detail, style = MaterialTheme.typography.bodySmall)
                        if (isDanger) {
                            Text(
                                text = fmt(s.keepAliveAuditRiskDescFmt, "pkg" to helper.packageName),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (isAuditing) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isAuditing = true
                                    ignoringBattery = helper.isIgnoringBatteryOptimizations()
                                    helper.auditPersistentRootGrant()
                                    isAuditing = false
                                }
                            },
                            enabled = !isAuditing,
                        ) {
                            Text(s.keepAliveRecheckRootBtn)
                        }
                    }
                }

                // 2. Base Non-Root Keep-Alive Layer
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(s.keepAliveBaseLayerTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = s.keepAliveBaseLayerDesc,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.keepAliveDozeTitle, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = if (ignoringBattery) s.keepAliveDozeGranted else s.keepAliveDozeNotGranted,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(helper.createIgnoreBatteryOptimizationsIntent())
                                    }
                                },
                            ) {
                                Text(s.keepAliveGoSettingsBtn)
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.keepAliveWakeLockTitle, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = s.keepAliveWakeLockDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings?.keepWakeLock ?: true,
                                onCheckedChange = { enabled ->
                                    scope.launch { container.preferencesStore.setKeepWakeLock(enabled) }
                                },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.keepAliveBootAutoStartTitle, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = s.keepAliveBootAutoStartDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings?.autoStartOnBoot ?: false,
                                onCheckedChange = { enabled ->
                                    scope.launch { container.preferencesStore.setAutoStartOnBoot(enabled) }
                                },
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(helper.createAppDetailsSettingsIntent()) }
                            },
                        ) {
                            Text(s.keepAliveOpenAppDetailsBtn)
                        }
                    }
                }

                // 3. Path A: Recommended Default (Zero su)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(s.keepAlivePathATitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = s.keepAlivePathADesc,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Surface(
                            color = PiWebPalette.BgPanel,
                            border = piWebCardBorder(),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = pathAScript,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        Button(
                            onClick = { copyToClipboard("Pi-Web Keep-Alive Script", pathAScript) },
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                            Text(s.keepAliveCopyScriptBtn)
                        }

                        HorizontalDivider()
                        Text(s.keepAliveExternalToolsTitle, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = fmt(s.keepAliveExternalToolsGuideFmt, "pkg" to helper.packageName),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // 4. Path B: Optional One-Time su (Revoke Immediately)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(PiWebPalette.BgSubtle),
                    border = piWebCardBorder(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(s.keepAlivePathBTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = s.keepAlivePathBDesc,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (isApplyingPathB) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Button(
                            onClick = { showPathBConfirmDialog = true },
                            enabled = !isApplyingPathB,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary,
                            ),
                        ) {
                            Text(s.keepAlivePathBRunBtn)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(64.dp))
            }
        }
    }

    if (showPathBConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPathBConfirmDialog = false },
            title = { Text(s.keepAlivePathBConfirmTitle) },
            text = { Text(s.keepAlivePathBConfirmText) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPathBConfirmDialog = false
                        scope.launch {
                            isApplyingPathB = true
                            container.preferencesStore.setHasEverUsedOneTimeSu(true)
                            pathBResult = helper.applyOneTimeRootKeepAlive()
                            ignoringBattery = helper.isIgnoringBatteryOptimizations()
                            isApplyingPathB = false
                        }
                    },
                ) {
                    Text(s.keepAlivePathBConfirmBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPathBConfirmDialog = false }) {
                    Text(s.cancel)
                }
            },
        )
    }

    val applied = pathBResult
    if (applied != null) {
        AlertDialog(
            onDismissRequest = { pathBResult = null },
            title = {
                Text(if (applied.success) s.keepAlivePathBResultSuccessTitle else s.keepAlivePathBResultPartialTitle)
            },
            text = {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fmt(s.keepAliveExitCodeFmt, "code" to applied.exitCode))
                        if (applied.stderr.isNotBlank()) {
                            Text(
                                text = applied.stderr.take(400),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                        HorizontalDivider()
                        Text(
                            text = fmt(s.keepAliveRevokeHeaderFmt, "pkg" to helper.packageName),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = s.keepAliveRevokeSteps,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pathBResult = null
                        scope.launch {
                            isAuditing = true
                            helper.auditPersistentRootGrant()
                            isAuditing = false
                        }
                    },
                ) {
                    Text(s.keepAliveRevokeRecheckBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { pathBResult = null }) {
                    Text(s.later)
                }
            },
        )
    }
}
