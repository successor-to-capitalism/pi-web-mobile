/**
 * First-launch initialization wizard and engine diagnostic console.
 *
 * Uses sharp 90-degree corners and edge-to-edge hairline-divided sections without outer card gaps.
 * Includes language selection, ARM64 ABI & free space check, online/local Rootfs import
 * (`.tar.zst`/`.tar.xz`/`.tar.gz`/`.tar`), Basic Auth status, and copyable logs.
 */
package com.piwebmobile.ui.wizard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.engine.RootfsInstallState
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LANGUAGE_TAG_AUTO
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.common.LanguageSelectorCard
import com.piwebmobile.ui.theme.PiWebPageHeader
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSection
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebSecondaryButtonColors
import com.piwebmobile.ui.theme.piWebTextFieldColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun BootWizardScreen(
    container: AppContainer,
    onReadyContinue: () -> Unit = {},
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val installState by container.rootfsManager.state.collectAsState()
    val engineStatus by EngineStateHolder.status.collectAsState()
    val recentLogs by container.logStore.recentLines.collectAsState()

    var manifestUrlInput by remember(settings?.manifestUrl) {
        mutableStateOf(settings?.manifestUrl.orEmpty())
    }
    var isInstalled by remember(installState) {
        mutableStateOf(container.rootfsManager.isInstalled())
    }

    val isArm64 = remember { Build.SUPPORTED_ABIS.any { it == "arm64-v8a" } }
    val freeGb = remember(installState) {
        container.rootfsManager.availableStorageBytes() / (1024.0 * 1024.0 * 1024.0)
    }

    val isBusy = installState is RootfsInstallState.FetchingManifest ||
        installState is RootfsInstallState.Downloading ||
        installState is RootfsInstallState.Verifying ||
        installState is RootfsInstallState.Extracting

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, AppI18n.strings().copiedToClipboard, Toast.LENGTH_SHORT).show()
    }

    suspend fun stopAllProotSessionsForRootfsOp() {
        container.terminalSessionManager.closeAllBashSessionsAndWait()
        if (EngineStateHolder.status.value.phase != EnginePhase.STOPPED) {
            EngineService.stop(context)
            withTimeoutOrNull(12_000L) {
                EngineStateHolder.status.first {
                    it.phase == EnginePhase.STOPPED || it.phase == EnginePhase.ERROR
                }
            }
            delay(300L)
        }
    }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    container.rootfsManager.installOrUpdateFromSafUri(
                        uri = uri,
                        onBeforeSwapStopEngine = { stopAllProotSessionsForRootfsOp() },
                    )
                }.onSuccess {
                    isInstalled = container.rootfsManager.isInstalled()
                    val bundled = container.rootfsManager.consumeLastBundledRestore()
                    if (bundled != null && bundled.hasAny) {
                        val parts = buildList {
                            if (bundled.workspaceRestored) add("/workspace (${bundled.workspaceFiles})")
                            if (bundled.piAgentRestored) add("~/.pi/agent (${bundled.piAgentFiles})")
                        }.joinToString(" · ")
                        Toast.makeText(
                            context,
                            fmt(AppI18n.strings().rootfsBundledDataRestoredFmt, "items" to parts),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    EngineService.start(context)
                }
            }
        }
    }

    Scaffold(containerColor = PiWebPalette.Bg) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(PiWebPalette.Bg),
        ) {
            PiWebPageHeader(title = s.wizardTitle)

            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    // 0. Language Selector Section
                    LanguageSelectorCard(
                        selectedLanguageTag = settings?.languageTag ?: LANGUAGE_TAG_AUTO,
                        onSelectLanguageTag = { tag ->
                            AppI18n.setLanguageTag(tag)
                            scope.launch {
                                container.preferencesStore.setLanguageTag(tag)
                            }
                        },
                    )

                    // 1. Environment Check Section
                    PiWebSection(contentSpacing = 6.dp) {
                        Text(s.wizardStep1Title, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                        val archStatus = if (isArm64) {
                            "arm64-v8a (OK)"
                        } else {
                            fmt(s.wizardArchUnsupportedFmt, "abis" to Build.SUPPORTED_ABIS.joinToString())
                        }
                        Text(fmt(s.wizardArchSupportFmt, "status" to archStatus), color = PiWebPalette.Text)
                        Text(fmt(s.wizardFreeSpaceFmt, "gb" to "%.2f".format(freeGb)), color = PiWebPalette.Text)
                        val rootfsStatus = if (isInstalled) {
                            fmt(
                                s.wizardRootfsInstalledFmt,
                                "version" to (settings?.rootfsMeta?.rootfsVersion?.ifEmpty { "debian-pi" } ?: "debian-pi"),
                            )
                        } else {
                            s.wizardRootfsNotInstalled
                        }
                        Text(fmt(s.wizardRootfsStatusFmt, "status" to rootfsStatus), color = PiWebPalette.Text)
                        if (settings?.rootfsMeta?.nodeVersion?.isNotEmpty() == true) {
                            Text(
                                text = "Node: ${settings?.rootfsMeta?.nodeVersion} · pi-web: ${settings?.rootfsMeta?.piWebVersion}",
                                color = PiWebPalette.TextMuted,
                            )
                        }
                    }

                    // 2. Rootfs Acquisition Section
                    PiWebSection {
                        Text(s.wizardStep2Title, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                        DisableSelection {
                            OutlinedTextField(
                                value = manifestUrlInput,
                                onValueChange = { manifestUrlInput = it },
                                label = { Text(s.wizardManifestUrlLabel) },
                                placeholder = { Text("https://github.com/<owner>/<repo>/releases/latest/download/manifest.json") },
                                singleLine = true,
                                shape = PiWebSharpShape,
                                colors = piWebTextFieldColors(),
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            text = s.wizardArchiveFormatHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = PiWebPalette.TextMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                shape = PiWebSharpShape,
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            container.rootfsManager.installOrUpdateFromManifest(
                                                manifestUrl = manifestUrlInput,
                                                onBeforeSwapStopEngine = { stopAllProotSessionsForRootfsOp() },
                                            )
                                        }.onSuccess {
                                            isInstalled = container.rootfsManager.isInstalled()
                                            EngineService.start(context)
                                        }
                                    }
                                },
                                enabled = !isBusy && isArm64 && manifestUrlInput.trim().startsWith("http"),
                            ) {
                                Text(if (isInstalled) s.wizardUpdateRootfsOnline else s.wizardDownloadAndInstall)
                            }
                            Button(
                                shape = PiWebSharpShape,
                                colors = piWebSecondaryButtonColors(),
                                onClick = { safPicker.launch(arrayOf("*/*")) },
                                enabled = !isBusy && isArm64,
                            ) {
                                Text(s.wizardImportLocalTarXz)
                            }
                        }

                        InstallProgressSection(
                            state = installState,
                            onCopyError = { errText -> copyText("Rootfs Error", errText) },
                        )
                    }

                    // 3. Engine & Auth Verification Section
                    PiWebSection(containerColor = PiWebPalette.BgSubtle, contentSpacing = 8.dp) {
                        Text(s.wizardStep3Title, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                        Text(
                            text = fmt(
                                s.wizardEnginePhaseFmt,
                                "phase" to engineStatus.phase,
                                "detail" to engineStatus.detail,
                            ),
                            color = PiWebPalette.Text,
                        )
                        Text(
                            text = fmt(
                                s.wizardEngineMetricsFmt,
                                "pid" to (engineStatus.pid ?: "-"),
                                "mem" to (engineStatus.memoryMb?.let { "$it MB" } ?: "-"),
                                "restarts" to engineStatus.restartCount,
                            ),
                            color = PiWebPalette.TextMuted,
                        )
                        val probeLabel = if (engineStatus.lastAuthProbeOk) s.wizardProbeOk else s.wizardProbeNotReady
                        val rejectLabel = when (engineStatus.unauthenticatedRejectedOk) {
                            true -> s.wizardUnauthRejected
                            false -> s.wizardUnauthNotRejected
                            null -> s.wizardUnauthPending
                        }
                        Text(
                            text = fmt(
                                s.wizardAuthStatusFmt,
                                "probe" to probeLabel,
                                "reject" to rejectLabel,
                            ),
                            color = PiWebPalette.TextMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                shape = PiWebSharpShape,
                                onClick = { EngineService.start(context) },
                                enabled = isInstalled && !isBusy,
                            ) {
                                Text(s.wizardStartEngine)
                            }
                            Button(
                                shape = PiWebSharpShape,
                                colors = piWebSecondaryButtonColors(),
                                onClick = { EngineService.restart(context) },
                                enabled = isInstalled && !isBusy,
                            ) {
                                Text(s.restart)
                            }
                            Button(
                                shape = PiWebSharpShape,
                                colors = piWebSecondaryButtonColors(),
                                onClick = { EngineService.stop(context) },
                                enabled = engineStatus.phase != EnginePhase.STOPPED,
                            ) {
                                Text(s.stop)
                            }
                            Button(
                                shape = PiWebSharpShape,
                                colors = piWebSecondaryButtonColors(),
                                onClick = { EngineService.probeNow(context) },
                                enabled = engineStatus.phase == EnginePhase.RUNNING,
                            ) {
                                Text(s.wizardAuthSelfCheck)
                            }
                        }
                        if (engineStatus.phase == EnginePhase.RUNNING) {
                            Button(
                                shape = PiWebSharpShape,
                                onClick = onReadyContinue,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(s.wizardEnterWorkspace)
                            }
                        }
                    }

                    // 4. Recent Engine Logs
                    PiWebSection(showBottomDivider = false, contentSpacing = 6.dp) {
                        val displayLogs = if (recentLogs.isEmpty()) {
                            s.wizardNoLogs
                        } else {
                            recentLogs.takeLast(80).joinToString("\n")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = s.wizardEngineLogsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = PiWebPalette.Text,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                shape = PiWebSharpShape,
                                onClick = { copyText("Engine Logs", displayLogs) },
                                enabled = recentLogs.isNotEmpty(),
                            ) {
                                Text(s.wizardCopyLogs)
                            }
                        }
                        Text(
                            text = displayLogs,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = PiWebPalette.TextMuted,
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun InstallProgressSection(
    state: RootfsInstallState,
    onCopyError: (String) -> Unit,
) {
    val s = LocalAppStrings.current
    when (state) {
        RootfsInstallState.Idle -> Unit
        is RootfsInstallState.FetchingManifest -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(s.wizardFetchingManifest)
        }

        is RootfsInstallState.Downloading -> {
            if (state.totalBytes > 0L) {
                val fraction = (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                val mbDone = state.downloadedBytes / (1024.0 * 1024.0)
                val mbTotal = state.totalBytes / (1024.0 * 1024.0)
                val mode = if (state.resumed) s.wizardResumingDownload else s.wizardDownloading
                Text(
                    fmt(
                        s.wizardDownloadProgressFmt,
                        "mode" to mode,
                        "done" to "%.1f".format(mbDone),
                        "total" to "%.1f".format(mbTotal),
                        "percent" to (fraction * 100).toInt(),
                    ),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    fmt(
                        s.wizardDownloadedUnknownFmt,
                        "done" to "%.1f".format(state.downloadedBytes / (1024.0 * 1024.0)),
                    ),
                )
            }
        }

        is RootfsInstallState.Verifying -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(state.message)
        }

        is RootfsInstallState.Extracting -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                fmt(
                    s.wizardExtractingFmt,
                    "stage" to state.stage,
                    "detail" to state.detail,
                ).trim(),
            )
        }

        is RootfsInstallState.Ready -> {
            Text(
                text = fmt(
                    s.wizardInstallReadyFmt,
                    "version" to state.meta.rootfsVersion,
                    "node" to state.meta.nodeVersion,
                    "piWeb" to state.meta.piWebVersion,
                ),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        is RootfsInstallState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = fmt(s.wizardInstallFailedFmt, "message" to state.message),
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(shape = PiWebSharpShape, onClick = { onCopyError(state.message) }) {
                    Text(s.wizardCopyError)
                }
            }
        }
    }
}
