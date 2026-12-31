/**
 * First-launch initialization wizard and engine diagnostic console.
 *
 * Includes language selection, checks ARM64 ABI and free space, downloads/imports Rootfs
 * (supporting `.tar.xz`/`.tar.gz`/`.tar`), displays Basic Auth status, and provides
 * selectable/copyable logs and errors.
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
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.piWebCardBorder
import com.piwebmobile.ui.theme.piWebCardColors
import kotlinx.coroutines.launch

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

    // Pre-warm GeckoRuntime on Main thread as soon as extraction/engine boot starts
    // so entering the workspace has zero Gecko startup latency.
    androidx.compose.runtime.LaunchedEffect(isInstalled, installState) {
        if (isInstalled || installState is RootfsInstallState.Extracting || installState is RootfsInstallState.Ready) {
            container.geckoRuntimeHolder.getOrCreateRuntime()
        }
    }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, AppI18n.strings().copiedToClipboard, Toast.LENGTH_SHORT).show()
    }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    container.rootfsManager.installOrUpdateFromSafUri(
                        uri = uri,
                        onBeforeSwapStopEngine = { EngineService.stop(context) },
                    )
                }.onSuccess {
                    isInstalled = container.rootfsManager.isInstalled()
                    EngineService.start(context)
                }
            }
        }
    }

    Scaffold(containerColor = PiWebPalette.Bg) { innerPadding ->
        SelectionContainer {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = s.wizardTitle,
                    style = MaterialTheme.typography.headlineSmall,
                )

                // 0. Language Selector Card
                LanguageSelectorCard(
                    selectedLanguageTag = settings?.languageTag ?: LANGUAGE_TAG_AUTO,
                    onSelectLanguageTag = { tag ->
                        AppI18n.setLanguageTag(tag)
                        scope.launch {
                            container.preferencesStore.setLanguageTag(tag)
                        }
                    },
                )

                // 1. Environment Check Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(s.wizardStep1Title, style = MaterialTheme.typography.titleMedium)
                        val archStatus = if (isArm64) {
                            "arm64-v8a (OK)"
                        } else {
                            fmt(s.wizardArchUnsupportedFmt, "abis" to Build.SUPPORTED_ABIS.joinToString())
                        }
                        Text(fmt(s.wizardArchSupportFmt, "status" to archStatus))
                        Text(fmt(s.wizardFreeSpaceFmt, "gb" to "%.2f".format(freeGb)))
                        val rootfsStatus = if (isInstalled) {
                            fmt(
                                s.wizardRootfsInstalledFmt,
                                "version" to (settings?.rootfsMeta?.rootfsVersion?.ifEmpty { "debian-pi" } ?: "debian-pi"),
                            )
                        } else {
                            s.wizardRootfsNotInstalled
                        }
                        Text(fmt(s.wizardRootfsStatusFmt, "status" to rootfsStatus))
                        if (settings?.rootfsMeta?.nodeVersion?.isNotEmpty() == true) {
                            Text("Node: ${settings?.rootfsMeta?.nodeVersion} · pi-web: ${settings?.rootfsMeta?.piWebVersion}")
                        }
                    }
                }

                // 2. Rootfs Acquisition Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(s.wizardStep2Title, style = MaterialTheme.typography.titleMedium)
                        DisableSelection {
                            OutlinedTextField(
                                value = manifestUrlInput,
                                onValueChange = { manifestUrlInput = it },
                                label = { Text(s.wizardManifestUrlLabel) },
                                placeholder = { Text("https://github.com/<owner>/<repo>/releases/latest/download/manifest.json") },
                                singleLine = true,
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            text = s.wizardArchiveFormatHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            container.rootfsManager.installOrUpdateFromManifest(
                                                manifestUrl = manifestUrlInput,
                                                onBeforeSwapStopEngine = { EngineService.stop(context) },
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
                            OutlinedButton(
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
                }

                // 3. Engine & Auth Verification Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(PiWebPalette.BgSubtle),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(s.wizardStep3Title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            fmt(
                                s.wizardEnginePhaseFmt,
                                "phase" to engineStatus.phase,
                                "detail" to engineStatus.detail,
                            ),
                        )
                        Text(
                            fmt(
                                s.wizardEngineMetricsFmt,
                                "pid" to (engineStatus.pid ?: "-"),
                                "mem" to (engineStatus.memoryMb?.let { "$it MB" } ?: "-"),
                                "restarts" to engineStatus.restartCount,
                            ),
                        )
                        val probeLabel = if (engineStatus.lastAuthProbeOk) s.wizardProbeOk else s.wizardProbeNotReady
                        val rejectLabel = when (engineStatus.unauthenticatedRejectedOk) {
                            true -> s.wizardUnauthRejected
                            false -> s.wizardUnauthNotRejected
                            null -> s.wizardUnauthPending
                        }
                        Text(
                            fmt(
                                s.wizardAuthStatusFmt,
                                "probe" to probeLabel,
                                "reject" to rejectLabel,
                            ),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { EngineService.start(context) },
                                enabled = isInstalled && !isBusy,
                            ) {
                                Text(s.wizardStartEngine)
                            }
                            OutlinedButton(
                                onClick = { EngineService.restart(context) },
                                enabled = isInstalled && !isBusy,
                            ) {
                                Text(s.restart)
                            }
                            OutlinedButton(
                                onClick = { EngineService.stop(context) },
                                enabled = engineStatus.phase != EnginePhase.STOPPED,
                            ) {
                                Text(s.stop)
                            }
                            OutlinedButton(
                                onClick = { EngineService.probeNow(context) },
                                enabled = engineStatus.phase == EnginePhase.RUNNING,
                            ) {
                                Text(s.wizardAuthSelfCheck)
                            }
                        }
                        if (engineStatus.phase == EnginePhase.RUNNING) {
                            Button(
                                onClick = onReadyContinue,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(s.wizardEnterWorkspace)
                            }
                        }
                    }
                }

                // 4. Recent Engine Logs
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { copyText("Engine Logs", displayLogs) },
                                enabled = recentLogs.isNotEmpty(),
                            ) {
                                Text(s.wizardCopyLogs)
                            }
                        }
                        HorizontalDivider()
                        Text(
                            text = displayLogs,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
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
                TextButton(onClick = { onCopyError(state.message) }) {
                    Text(s.wizardCopyError)
                }
            }
        }
    }
}
