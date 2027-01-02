// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Settings & Private Workspace File Bridge screen.
 *
 * Uses a sharp-cornered, zero-gap, hairline-divided layout aligned with upstream `agegr/pi-web`.
 * Houses Keep-Alive Center entry, Appearance theme templates (14 upstream palettes with two-way
 * sync), Language switcher, Screen Orientation lock, CSS Web Zoom, SAF `/workspace` file bridge,
 * `~/.pi/agent` backup/restore, container HTTP/HTTPS proxy settings, `@agegr/pi-web@latest`
 * upgrade, and atomic Rootfs updates.
 */
package com.piwebmobile.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.data.DEFAULT_WEB_ZOOM_PERCENT
import com.piwebmobile.data.InstalledRootfsMeta
import com.piwebmobile.data.MAX_WEB_ZOOM_PERCENT
import com.piwebmobile.data.MIN_WEB_ZOOM_PERCENT
import com.piwebmobile.data.ProxySettings
import com.piwebmobile.data.ScreenOrientationMode
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.engine.PdnProotRuntime
import com.piwebmobile.engine.RootAuditState
import com.piwebmobile.engine.RootfsInstallState
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LANGUAGE_TAG_AUTO
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.storage.ProotExportOptions
import com.piwebmobile.storage.ProotExportState
import com.piwebmobile.storage.WorkspaceEntryInfo
import com.piwebmobile.ui.common.LanguageSelectorCard
import com.piwebmobile.ui.common.ThemeSelectorSection
import com.piwebmobile.ui.theme.AppThemeHolder
import com.piwebmobile.ui.theme.PiWebPageHeader
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSection
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebSecondaryButtonColors
import com.piwebmobile.ui.theme.piWebTextFieldColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private enum class ExportFormat {
    ZIP,
    TAR_GZ,
}

@Composable
fun SettingsScreen(
    container: AppContainer,
    openKeepAliveInitially: Boolean = false,
    onBackToWeb: () -> Unit = {},
) {
    var showKeepAliveCenter by rememberSaveable { mutableStateOf(openKeepAliveInitially) }
    var showLegalNotices by rememberSaveable { mutableStateOf(false) }

    if (showKeepAliveCenter) {
        KeepAliveCenterScreen(
            container = container,
            onBack = { showKeepAliveCenter = false },
        )
        return
    }

    if (showLegalNotices) {
        LegalNoticesScreen(
            onBack = { showLegalNotices = false },
        )
        return
    }

    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val currentThemePref by AppThemeHolder.preference.collectAsState()
    val engineStatus by EngineStateHolder.status.collectAsState()
    val installState by container.rootfsManager.state.collectAsState()
    val exportState by container.workspaceTransferManager.prootExportState.collectAsState()
    val rootAudit by container.keepAliveHelper.rootAudit.collectAsState()

    var entries by remember { mutableStateOf<List<WorkspaceEntryInfo>>(emptyList()) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var includeCredentialsInBackup by rememberSaveable { mutableStateOf(false) }

    var showExportRootfsDialog by rememberSaveable { mutableStateOf(false) }
    var exportIncludeWorkspace by rememberSaveable { mutableStateOf(false) }
    var exportIncludePiAgent by rememberSaveable { mutableStateOf(false) }
    var exportIncludePiAgentCreds by rememberSaveable { mutableStateOf(false) }
    var pendingProotExportOptions by remember { mutableStateOf(ProotExportOptions()) }

    var pendingExportEntry by remember { mutableStateOf<String?>(null) }
    var pendingExportFormat by remember { mutableStateOf(ExportFormat.ZIP) }
    var pendingDeleteEntry by remember { mutableStateOf<String?>(null) }

    var httpProxyInput by remember(settings?.proxy?.httpProxy) {
        mutableStateOf(settings?.proxy?.httpProxy.orEmpty())
    }
    var httpsProxyInput by remember(settings?.proxy?.httpsProxy) {
        mutableStateOf(settings?.proxy?.httpsProxy.orEmpty())
    }
    var noProxyInput by remember(settings?.proxy?.noProxy) {
        mutableStateOf(settings?.proxy?.noProxy ?: "127.0.0.1,localhost")
    }

    fun refreshWorkspaceEntries() {
        scope.launch {
            entries = container.workspaceTransferManager.listWorkspaceEntries()
        }
    }

    LaunchedEffect(Unit) {
        refreshWorkspaceEntries()
    }

    fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun copyErrorText(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Rootfs Error", text))
        showToast(AppI18n.strings().copiedToClipboard)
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

    // SAF Launchers
    val importFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = fmt(str.settingsBusyImportFilesFmt, "count" to uris.size)
            runCatching { container.workspaceTransferManager.importFiles(uris) }
                .onSuccess { summary ->
                    showToast(
                        fmt(
                            str.settingsToastImportFilesOkFmt,
                            "title" to summary.title,
                            "count" to summary.filesCount,
                            "size" to formatBytes(summary.bytesProcessed),
                        ),
                    )
                    refreshWorkspaceEntries()
                }
                .onFailure { showToast(fmt(str.settingsToastImportFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val importArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = str.settingsBusyImportArchive
            runCatching { container.workspaceTransferManager.importArchiveToWorkspace(uri) }
                .onSuccess { summary ->
                    showToast(
                        fmt(
                            str.settingsToastImportTargetOkFmt,
                            "title" to summary.title,
                            "target" to summary.targetDescription,
                            "count" to summary.filesCount,
                        ),
                    )
                    refreshWorkspaceEntries()
                }
                .onFailure { showToast(fmt(str.settingsToastImportArchiveFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val importFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = str.settingsBusyImportFolder
            runCatching { container.workspaceTransferManager.importFolderTree(uri) }
                .onSuccess { summary ->
                    showToast(
                        fmt(
                            str.settingsToastImportTargetOkFmt,
                            "title" to summary.title,
                            "target" to summary.targetDescription,
                            "count" to summary.filesCount,
                        ),
                    )
                    refreshWorkspaceEntries()
                }
                .onFailure { showToast(fmt(str.settingsToastImportFolderFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        val entryName = pendingExportEntry ?: return@rememberLauncherForActivityResult
        pendingExportEntry = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = fmt(str.settingsBusyExportZipFmt, "name" to entryName)
            runCatching { container.workspaceTransferManager.exportWorkspaceEntryAsZip(entryName, uri) }
                .onSuccess {
                    showToast(
                        fmt(
                            str.settingsToastExportOkFmt,
                            "title" to it.title,
                            "count" to it.filesCount,
                            "size" to formatBytes(it.bytesProcessed),
                        ),
                    )
                }
                .onFailure { showToast(fmt(str.settingsToastExportFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val exportTarGzLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gzip"),
    ) { uri: Uri? ->
        val entryName = pendingExportEntry ?: return@rememberLauncherForActivityResult
        pendingExportEntry = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = fmt(str.settingsBusyExportTarGzFmt, "name" to entryName)
            runCatching { container.workspaceTransferManager.exportWorkspaceEntryAsTarGz(entryName, uri) }
                .onSuccess {
                    showToast(
                        fmt(
                            str.settingsToastExportOkFmt,
                            "title" to it.title,
                            "count" to it.filesCount,
                            "size" to formatBytes(it.bytesProcessed),
                        ),
                    )
                }
                .onFailure { showToast(fmt(str.settingsToastExportFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val backupPiAgentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gzip"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = str.settingsBusyBackupAgent
            runCatching {
                container.workspaceTransferManager.backupPiAgentConfig(
                    destinationUri = uri,
                    includeCredentials = includeCredentialsInBackup,
                )
            }
                .onSuccess {
                    showToast(
                        fmt(
                            str.settingsToastBackupOkFmt,
                            "title" to it.title,
                            "count" to it.filesCount,
                            "desc" to it.targetDescription,
                        ),
                    )
                }
                .onFailure { showToast(fmt(str.settingsToastBackupFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val restorePiAgentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = str.settingsBusyRestoreAgent
            runCatching { container.workspaceTransferManager.restorePiAgentConfig(uri) }
                .onSuccess {
                    showToast(
                        fmt(
                            str.settingsToastRestoreOkFmt,
                            "title" to it.title,
                            "count" to it.filesCount,
                        ),
                    )
                }
                .onFailure { showToast(fmt(str.settingsToastRestoreFailedFmt, "reason" to it.message)) }
            busyMessage = null
        }
    }

    val importLocalRootfsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Run on process-wide appScope so switching tabs/views or orientation never cancels an active import.
        container.appScope.launch {
            val str = AppI18n.strings()
            val wasEngineActive = EngineStateHolder.status.value.phase != EnginePhase.STOPPED
            container.workspaceTransferManager.setProotExportState(ProotExportState.Idle)
            runCatching {
                container.rootfsManager.installOrUpdateFromSafUri(
                    uri = uri,
                    onBeforeSwapStopEngine = { stopAllProotSessionsForRootfsOp() },
                )
            }.onSuccess { meta ->
                val bundled = container.rootfsManager.consumeLastBundledRestore()
                val baseToast = fmt(
                    str.settingsToastRootfsUpdatedFmt,
                    "version" to meta.rootfsVersion,
                    "piWeb" to meta.piWebVersion,
                )
                val toastMsg = if (bundled != null && bundled.hasAny) {
                    val parts = buildList {
                        if (bundled.workspaceRestored) add("/workspace (${bundled.workspaceFiles})")
                        if (bundled.piAgentRestored) add("~/.pi/agent (${bundled.piAgentFiles})")
                    }.joinToString(" · ")
                    "$baseToast · ${fmt(str.rootfsBundledDataRestoredFmt, "items" to parts)}"
                } else {
                    baseToast
                }
                EngineService.start(context.applicationContext)
                withContext(Dispatchers.Main) {
                    if (bundled != null && bundled.workspaceRestored) {
                        refreshWorkspaceEntries()
                    }
                    showToast(toastMsg)
                }
            }.onFailure { err ->
                if (wasEngineActive && container.rootfsManager.isInstalled()) {
                    EngineService.start(context.applicationContext)
                }
                withContext(Dispatchers.Main) {
                    showToast(
                        fmt(
                            AppI18n.strings().settingsToastRootfsUpdateFailedFmt,
                            "reason" to (err.message ?: err.javaClass.simpleName),
                        ),
                    )
                }
            }
        }
    }

    val exportRootfsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gzip"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val selectedOptions = pendingProotExportOptions
        container.appScope.launch {
            val str = AppI18n.strings()
            val wasEngineActive = EngineStateHolder.status.value.phase != EnginePhase.STOPPED
            container.workspaceTransferManager.setProotExportState(
                ProotExportState.Running(str.settingsBusyExportRootfsStopping),
            )
            try {
                stopAllProotSessionsForRootfsOp()

                val summary = container.workspaceTransferManager.exportRootfsEnvironment(
                    destinationUri = uri,
                    instanceName = PdnProotRuntime.ROOTFS_INSTANCE_NAME,
                    options = selectedOptions,
                    onProgress = { stage, processed, total ->
                        val curStr = AppI18n.strings()
                        val msg = when {
                            stage == "bundling" -> curStr.settingsBusyExportRootfsBundling
                            stage == "writing" && total > 0L -> fmt(
                                curStr.settingsBusyExportRootfsWritingFmt,
                                "done" to formatBytes(processed),
                                "total" to formatBytes(total),
                            )
                            else -> fmt(
                                curStr.settingsBusyExportRootfsPackingFmt,
                                "size" to formatBytes(processed),
                            )
                        }
                        container.workspaceTransferManager.setProotExportState(
                            ProotExportState.Running(msg),
                        )
                    },
                )
                container.workspaceTransferManager.setProotExportState(ProotExportState.Idle)
                withContext(Dispatchers.Main) {
                    showToast(
                        fmt(
                            AppI18n.strings().settingsToastExportRootfsOkFmt,
                            "size" to formatBytes(summary.bytesProcessed),
                        ),
                    )
                }
            } catch (e: Exception) {
                val reason = e.message ?: e.javaClass.simpleName
                container.workspaceTransferManager.setProotExportState(ProotExportState.Failed(reason))
                withContext(Dispatchers.Main) {
                    showToast(
                        fmt(
                            AppI18n.strings().settingsToastExportRootfsFailedFmt,
                            "reason" to reason,
                        ),
                    )
                }
            } finally {
                if (wasEngineActive && container.rootfsManager.isInstalled()) {
                    EngineService.start(context.applicationContext)
                }
            }
        }
    }

    val isRootfsBusy = installState is RootfsInstallState.FetchingManifest ||
        installState is RootfsInstallState.Downloading ||
        installState is RootfsInstallState.Verifying ||
        installState is RootfsInstallState.Extracting
    val isExportBusy = exportState is ProotExportState.Running
    val isAnyBusy = busyMessage != null || isRootfsBusy || isExportBusy

    val topBusyText = busyMessage
        ?: (exportState as? ProotExportState.Running)?.message
        ?: when (val st = installState) {
            is RootfsInstallState.FetchingManifest -> s.wizardFetchingManifest
            is RootfsInstallState.Downloading -> if (st.totalBytes > 0L) {
                val pct = ((st.downloadedBytes.toFloat() / st.totalBytes.toFloat()).coerceIn(0f, 1f) * 100).toInt()
                fmt(
                    s.wizardDownloadProgressFmt,
                    "mode" to (if (st.resumed) s.wizardResumingDownload else s.wizardDownloading),
                    "done" to "%.1f".format(st.downloadedBytes / (1024.0 * 1024.0)),
                    "total" to "%.1f".format(st.totalBytes / (1024.0 * 1024.0)),
                    "percent" to pct,
                )
            } else {
                fmt(
                    s.wizardDownloadedUnknownFmt,
                    "done" to "%.1f".format(st.downloadedBytes / (1024.0 * 1024.0)),
                )
            }
            is RootfsInstallState.Verifying -> st.message
            is RootfsInstallState.Extracting -> fmt(
                s.wizardExtractingFmt,
                "stage" to st.stage,
                "detail" to st.detail,
            ).trim()
            else -> null
        }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PiWebPalette.Bg),
    ) {
        PiWebPageHeader(title = s.settingsTitle)

        SelectionContainer(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (topBusyText != null) {
                    PiWebSection(containerColor = PiWebPalette.BgPanel, contentSpacing = 6.dp) {
                        Text(topBusyText, style = MaterialTheme.typography.bodyMedium, color = PiWebPalette.Text)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                // 1. Appearance / Theme Template Selector (14 upstream palettes + two-way sync)
                ThemeSelectorSection(
                    selectedPreference = currentThemePref,
                    onSelectPreference = { pref ->
                        AppThemeHolder.setPreference(pref.id, markExplicit = true)
                        scope.launch {
                            container.preferencesStore.setThemePreference(pref.id)
                        }
                    },
                )

                // 2. Language Selector (aligned with upstream Pi-Web 7 locales + Follow System)
                LanguageSelectorCard(
                    selectedLanguageTag = settings?.languageTag ?: LANGUAGE_TAG_AUTO,
                    onSelectLanguageTag = { tag ->
                        AppI18n.setLanguageTag(tag)
                        scope.launch {
                            container.preferencesStore.setLanguageTag(tag)
                        }
                    },
                )

                // 3. Keep-Alive Center Entry Section (with persistent Root risk alert)
                val hasRootRisk = rootAudit.state == RootAuditState.PERSISTENT_ROOT_DETECTED
                PiWebSection(
                    containerColor = if (hasRootRisk) PiWebPalette.DangerBg else PiWebPalette.Bg,
                    dividerColor = if (hasRootRisk) PiWebPalette.DangerBorder else PiWebPalette.Border,
                    contentSpacing = 8.dp,
                ) {
                    val sectionFg = if (hasRootRisk) PiWebPalette.Danger else PiWebPalette.Text
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (hasRootRisk) Icons.Default.Warning else Icons.Default.Security,
                            contentDescription = null,
                            tint = sectionFg,
                        )
                        Text(
                            text = if (hasRootRisk) s.settingsKeepAliveRiskTitle else s.settingsKeepAliveTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = sectionFg,
                        )
                    }
                    Text(
                        text = if (hasRootRisk) rootAudit.detail else s.settingsKeepAliveDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasRootRisk) PiWebPalette.Danger else PiWebPalette.TextMuted,
                    )
                    Button(
                        shape = PiWebSharpShape,
                        onClick = { showKeepAliveCenter = true },
                    ) {
                        Text(if (hasRootRisk) s.settingsKeepAliveFixRiskBtn else s.settingsKeepAliveOpenBtn)
                    }
                }

                // 4. Screen Orientation & Desktop Web Mode
                val currentOrientationMode = settings?.orientationMode ?: ScreenOrientationMode.FREE
                PiWebSection {
                    Text(s.settingsOrientationTitle, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                    Text(
                        text = s.settingsOrientationDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    val orientationOptions = listOf(
                        ScreenOrientationMode.LANDSCAPE to s.settingsOrientationLandscape,
                        ScreenOrientationMode.PORTRAIT to s.settingsOrientationPortrait,
                        ScreenOrientationMode.FREE to s.settingsOrientationFree,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(PiWebPalette.BgPanel, PiWebSharpShape),
                    ) {
                        orientationOptions.forEach { (mode, label) ->
                            val selected = currentOrientationMode == mode
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .background(if (selected) PiWebPalette.AccentSoft else PiWebPalette.BgPanel)
                                    .clickable {
                                        scope.launch {
                                            container.preferencesStore.setOrientationMode(mode)
                                        }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) PiWebPalette.Accent else PiWebPalette.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // 5. Web Zoom Control (CSS zoom + 100% viewport height compensation)
                val persistedZoom = settings?.webZoomPercent ?: DEFAULT_WEB_ZOOM_PERCENT
                var zoomSliderValue by remember(persistedZoom) {
                    mutableStateOf(persistedZoom.toFloat())
                }
                var zoomInputText by remember(persistedZoom) {
                    mutableStateOf(persistedZoom.toString())
                }
                val activeZoomInt = zoomSliderValue.toInt().coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT)

                fun applyZoomValue(rawPercent: Int, showClampToast: Boolean = false) {
                    val clamped = rawPercent.coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT)
                    zoomSliderValue = clamped.toFloat()
                    zoomInputText = clamped.toString()
                    container.webTabManager.setWebZoomPercent(clamped)
                    scope.launch {
                        container.preferencesStore.setWebZoomPercent(clamped)
                    }
                    if (showClampToast && clamped != rawPercent) {
                        Toast.makeText(
                            context,
                            fmt(
                                AppI18n.strings().settingsZoomClampedToastFmt,
                                "min" to MIN_WEB_ZOOM_PERCENT,
                                "max" to MAX_WEB_ZOOM_PERCENT,
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }

                fun submitZoomInput() {
                    val parsed = zoomInputText.trim().toIntOrNull()
                    if (parsed == null) {
                        zoomInputText = activeZoomInt.toString()
                        Toast.makeText(
                            context,
                            fmt(
                                AppI18n.strings().settingsZoomInvalidToastFmt,
                                "min" to MIN_WEB_ZOOM_PERCENT,
                                "max" to MAX_WEB_ZOOM_PERCENT,
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                        return
                    }
                    applyZoomValue(parsed, showClampToast = true)
                }

                PiWebSection {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(s.settingsZoomTitle, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                            Text(
                                text = "${activeZoomInt}%",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = PiWebPalette.Accent,
                                ),
                            )
                        }
                        TextButton(
                            shape = PiWebSharpShape,
                            onClick = { applyZoomValue(DEFAULT_WEB_ZOOM_PERCENT) },
                            enabled = activeZoomInt != DEFAULT_WEB_ZOOM_PERCENT,
                        ) {
                            Text(s.settingsZoomReset)
                        }
                    }
                    Text(
                        text = s.settingsZoomDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Slider(
                        value = zoomSliderValue,
                        onValueChange = { value ->
                            val rounded = value.toInt().coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT)
                            zoomSliderValue = rounded.toFloat()
                            zoomInputText = rounded.toString()
                            container.webTabManager.setWebZoomPercent(rounded)
                        },
                        onValueChangeFinished = {
                            val rounded = zoomSliderValue.toInt().coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT)
                            scope.launch {
                                container.preferencesStore.setWebZoomPercent(rounded)
                            }
                        },
                        valueRange = MIN_WEB_ZOOM_PERCENT.toFloat()..MAX_WEB_ZOOM_PERCENT.toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DisableSelection {
                            OutlinedTextField(
                                value = zoomInputText,
                                onValueChange = { raw ->
                                    zoomInputText = raw.filter { it.isDigit() }.take(3)
                                },
                                label = { Text(s.settingsZoomExactLabel) },
                                suffix = { Text("%") },
                                singleLine = true,
                                shape = PiWebSharpShape,
                                colors = piWebTextFieldColors(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { submitZoomInput() },
                                ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { submitZoomInput() },
                        ) {
                            Text(s.apply)
                        }
                    }
                    val zoomPresets = listOf(75, 85, 100, 115, 125)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(PiWebPalette.BgPanel, PiWebSharpShape),
                    ) {
                        zoomPresets.forEach { preset ->
                            val selected = activeZoomInt == preset
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .background(if (selected) PiWebPalette.AccentSoft else PiWebPalette.BgPanel)
                                    .clickable { applyZoomValue(preset) }
                                    .padding(vertical = 8.dp),
                            ) {
                                Text(
                                    text = "${preset}%",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) PiWebPalette.Accent else PiWebPalette.TextMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // 6. Private Workspace File Bridge (Zero MANAGE_EXTERNAL_STORAGE)
                PiWebSection {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.settingsWorkspaceTitle, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                        IconButton(onClick = { refreshWorkspaceEntries() }) {
                            Icon(Icons.Default.Refresh, contentDescription = s.cdRefreshWorkspace)
                        }
                    }
                    Text(
                        text = s.settingsWorkspaceDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            shape = PiWebSharpShape,
                            onClick = { importFilesLauncher.launch(arrayOf("*/*")) },
                            enabled = !isAnyBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.settingsImportFiles, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { importArchiveLauncher.launch(arrayOf("*/*")) },
                            enabled = !isAnyBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.settingsImportArchive, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { importFolderLauncher.launch(null) },
                            enabled = !isAnyBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.settingsImportFolder, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (entries.isEmpty()) {
                        Text(
                            text = s.settingsWorkspaceEmpty,
                            style = MaterialTheme.typography.bodySmall,
                            color = PiWebPalette.TextMuted,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(PiWebPalette.BgPanel, PiWebSharpShape),
                        ) {
                            entries.forEach { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                        contentDescription = null,
                                        tint = PiWebPalette.TextMuted,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = PiWebPalette.Text,
                                        )
                                        Text(
                                            text = "${if (entry.isDirectory) s.settingsEntryDirectory else s.settingsEntryFile} · ${formatBytes(entry.sizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = PiWebPalette.TextMuted,
                                        )
                                    }
                                    TextButton(
                                        shape = PiWebSharpShape,
                                        enabled = !isAnyBusy,
                                        onClick = {
                                            pendingExportEntry = entry.name
                                            pendingExportFormat = ExportFormat.ZIP
                                            exportZipLauncher.launch("${entry.name}.zip")
                                        },
                                    ) {
                                        Text("ZIP")
                                    }
                                    TextButton(
                                        shape = PiWebSharpShape,
                                        enabled = !isAnyBusy,
                                        onClick = {
                                            pendingExportEntry = entry.name
                                            pendingExportFormat = ExportFormat.TAR_GZ
                                            exportTarGzLauncher.launch("${entry.name}.tar.gz")
                                        },
                                    ) {
                                        Text("TGZ")
                                    }
                                    if (!entry.isDirectory) {
                                        IconButton(
                                            enabled = !isAnyBusy,
                                            onClick = {
                                                scope.launch {
                                                    val str = AppI18n.strings()
                                                    busyMessage = fmt(str.settingsBusyExportDownloadsFmt, "name" to entry.name)
                                                    runCatching {
                                                        container.workspaceTransferManager.exportSingleFileToDownloads(entry.name)
                                                    }
                                                        .onSuccess {
                                                            showToast(
                                                                fmt(str.settingsToastExportDownloadsOkFmt, "target" to it.targetDescription),
                                                            )
                                                        }
                                                        .onFailure {
                                                            showToast(fmt(str.settingsToastExportFailedFmt, "reason" to it.message))
                                                        }
                                                    busyMessage = null
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = s.cdExportDownloads)
                                        }
                                    }
                                    IconButton(
                                        enabled = !isAnyBusy,
                                        onClick = { pendingDeleteEntry = entry.name },
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = s.delete)
                                    }
                                }
                            }
                        }
                    }
                }

                // 7. Pi-Agent Config & Session Backup/Restore
                PiWebSection(contentSpacing = 8.dp) {
                    Text(s.settingsAgentBackupTitle, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                    Text(
                        text = s.settingsAgentBackupDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = includeCredentialsInBackup,
                            onCheckedChange = { includeCredentialsInBackup = it },
                        )
                        Text(
                            text = s.settingsIncludeCredentials,
                            style = MaterialTheme.typography.bodySmall,
                            color = PiWebPalette.Text,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            shape = PiWebSharpShape,
                            enabled = !isAnyBusy,
                            onClick = {
                                val suffix = if (includeCredentialsInBackup) "full" else "no-creds"
                                backupPiAgentLauncher.launch("pi-agent-backup-$suffix.tar.gz")
                            },
                        ) {
                            Text(s.settingsExportBackup)
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            enabled = !isAnyBusy,
                            onClick = { restorePiAgentLauncher.launch(arrayOf("*/*")) },
                        ) {
                            Text(s.settingsRestoreBackup)
                        }
                    }
                }

                // 8. Network Proxy Configuration
                PiWebSection(contentSpacing = 8.dp) {
                    Text(s.settingsProxyTitle, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                    DisableSelection {
                        OutlinedTextField(
                            value = httpProxyInput,
                            onValueChange = { httpProxyInput = it },
                            label = { Text("HTTP_PROXY") },
                            placeholder = { Text(s.settingsProxyPlaceholder) },
                            singleLine = true,
                            shape = PiWebSharpShape,
                            colors = piWebTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = httpsProxyInput,
                            onValueChange = { httpsProxyInput = it },
                            label = { Text("HTTPS_PROXY") },
                            placeholder = { Text(s.settingsProxyPlaceholder) },
                            singleLine = true,
                            shape = PiWebSharpShape,
                            colors = piWebTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = noProxyInput,
                            onValueChange = { noProxyInput = it },
                            label = { Text("NO_PROXY") },
                            singleLine = true,
                            shape = PiWebSharpShape,
                            colors = piWebTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            shape = PiWebSharpShape,
                            onClick = {
                                scope.launch {
                                    container.preferencesStore.setProxySettings(
                                        ProxySettings(
                                            httpProxy = httpProxyInput,
                                            httpsProxy = httpsProxyInput,
                                            noProxy = noProxyInput,
                                        ),
                                    )
                                    showToast(AppI18n.strings().settingsProxySavedToast)
                                    EngineService.restart(context)
                                }
                            },
                        ) {
                            Text(s.settingsProxySaveRestartBtn)
                        }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = {
                                httpProxyInput = ""
                                httpsProxyInput = ""
                                noProxyInput = "127.0.0.1,localhost"
                                scope.launch {
                                    container.preferencesStore.setProxySettings(ProxySettings())
                                    showToast(AppI18n.strings().settingsProxyClearedToast)
                                }
                            },
                        ) {
                            Text(s.clear)
                        }
                    }
                }

                // 9. Engine Control, Pi-Web Upgrade & Rootfs Atomic Update
                PiWebSection(showBottomDivider = false) {
                    Text(s.settingsEngineSectionTitle, style = MaterialTheme.typography.titleMedium, color = PiWebPalette.Text)
                    Text(
                        text = fmt(
                            s.settingsEngineStatusFmt,
                            "phase" to engineStatus.phase,
                            "detail" to engineStatus.detail,
                            "mem" to (engineStatus.memoryMb?.let { " · ${it} MB" }.orEmpty()),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    val meta = settings?.rootfsMeta
                    if (meta != null && meta.rootfsVersion.isNotBlank()) {
                        Text(
                            text = "Rootfs: ${meta.rootfsVersion} · Node: ${meta.nodeVersion} · pi-web: ${meta.piWebVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PiWebPalette.TextMuted,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { EngineService.start(context) },
                            enabled = !isAnyBusy,
                        ) { Text(s.start) }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { EngineService.restart(context) },
                            enabled = !isAnyBusy,
                        ) { Text(s.restart) }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { EngineService.stop(context) },
                            enabled = engineStatus.phase != EnginePhase.STOPPED,
                        ) { Text(s.stop) }
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = { EngineService.probeNow(context) },
                            enabled = engineStatus.phase == EnginePhase.RUNNING,
                        ) { Text(s.wizardAuthSelfCheck) }
                    }

                    Button(
                        shape = PiWebSharpShape,
                        enabled = !isAnyBusy && container.rootfsManager.isInstalled(),
                        onClick = {
                            scope.launch {
                                val str = AppI18n.strings()
                                busyMessage = str.settingsBusyUpgradePiWeb
                                val proxyEnv = container.preferencesStore.currentSettings().proxy.toEnvironmentMap()
                                val upgradeRes = withContext(Dispatchers.IO) {
                                    container.prootRuntime.upgradePiWebLatest(
                                        extraEnv = proxyEnv,
                                        onOutputLine = { container.logStore.appendHostLog("[npm] $it") },
                                    )
                                }
                                if (upgradeRes.success) {
                                    val prev = container.preferencesStore.currentSettings().rootfsMeta
                                    container.preferencesStore.saveInstalledRootfsMeta(
                                        InstalledRootfsMeta(
                                            rootfsVersion = prev.rootfsVersion,
                                            piWebVersion = upgradeRes.piWebVersion,
                                            nodeVersion = upgradeRes.nodeVersion,
                                            sha256 = prev.sha256,
                                            installedAtEpochMs = System.currentTimeMillis(),
                                        ),
                                    )
                                    showToast(
                                        fmt(str.settingsToastUpgradePiWebOkFmt, "version" to upgradeRes.piWebVersion),
                                    )
                                    EngineService.restart(context)
                                } else {
                                    showToast(
                                        fmt(str.settingsToastUpgradePiWebFailedFmt, "reason" to upgradeRes.errorMessage),
                                    )
                                }
                                busyMessage = null
                            }
                        },
                    ) {
                        Text(s.settingsUpgradePiWebBtn)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        shape = PiWebSharpShape,
                        enabled = !isAnyBusy,
                        onClick = { importLocalRootfsLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = s.settingsUpdateRootfsLocal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Button(
                        shape = PiWebSharpShape,
                        enabled = !isAnyBusy && container.rootfsManager.isInstalled(),
                        onClick = { showExportRootfsDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = s.settingsExportRootfsBtn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Text(
                        text = s.settingsExportRootfsDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )

                    SettingsRootfsProgressSection(
                        installState = installState,
                        exportState = exportState,
                        onCopyError = { copyErrorText(it) },
                    )

                    if (engineStatus.phase == EnginePhase.RUNNING) {
                        TextButton(shape = PiWebSharpShape, onClick = onBackToWeb) {
                            Text(s.settingsBackToWorkspace)
                        }
                    }
                }

                // 10. GPLv3 Appropriate Legal Notices & Open-Source Licenses entry
                PiWebSection(showBottomDivider = false, contentSpacing = 8.dp) {
                    Text(
                        text = s.settingsLegalEntryTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = PiWebPalette.Text,
                    )
                    Text(
                        text = s.settingsLegalEntryDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Button(
                        shape = PiWebSharpShape,
                        colors = piWebSecondaryButtonColors(),
                        onClick = { showLegalNotices = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(s.settingsLegalOpenBtn)
                    }
                }

                Spacer(modifier = Modifier.height(64.dp))
            }
        }
    }

    if (showExportRootfsDialog) {
        AlertDialog(
            onDismissRequest = { showExportRootfsDialog = false },
            shape = PiWebSharpShape,
            containerColor = PiWebPalette.Bg,
            title = { Text(s.settingsExportRootfsDialogTitle, color = PiWebPalette.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = s.settingsExportRootfsDialogDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { exportIncludeWorkspace = !exportIncludeWorkspace },
                    ) {
                        Checkbox(
                            checked = exportIncludeWorkspace,
                            onCheckedChange = { exportIncludeWorkspace = it },
                        )
                        Text(
                            text = s.settingsExportRootfsOptWorkspace,
                            style = MaterialTheme.typography.bodySmall,
                            color = PiWebPalette.Text,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                exportIncludePiAgent = !exportIncludePiAgent
                                if (!exportIncludePiAgent) exportIncludePiAgentCreds = false
                            },
                    ) {
                        Checkbox(
                            checked = exportIncludePiAgent,
                            onCheckedChange = {
                                exportIncludePiAgent = it
                                if (!it) exportIncludePiAgentCreds = false
                            },
                        )
                        Text(
                            text = s.settingsExportRootfsOptPiAgent,
                            style = MaterialTheme.typography.bodySmall,
                            color = PiWebPalette.Text,
                        )
                    }
                    if (exportIncludePiAgent) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp)
                                .clickable { exportIncludePiAgentCreds = !exportIncludePiAgentCreds },
                        ) {
                            Checkbox(
                                checked = exportIncludePiAgentCreds,
                                onCheckedChange = { exportIncludePiAgentCreds = it },
                            )
                            Text(
                                text = s.settingsExportRootfsOptPiAgentCreds,
                                style = MaterialTheme.typography.bodySmall,
                                color = PiWebPalette.TextMuted,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    shape = PiWebSharpShape,
                    onClick = {
                        showExportRootfsDialog = false
                        val opts = ProotExportOptions(
                            includeWorkspace = exportIncludeWorkspace,
                            includePiAgent = exportIncludePiAgent,
                            includePiAgentCredentials = exportIncludePiAgent && exportIncludePiAgentCreds,
                        )
                        pendingProotExportOptions = opts
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                        val suffix = if (opts.includeWorkspace || opts.includePiAgent) "-full" else ""
                        exportRootfsLauncher.launch("pi-web-proot$suffix-$stamp.tar.gz")
                    },
                ) {
                    Text(s.settingsExportRootfsConfirmBtn)
                }
            },
            dismissButton = {
                TextButton(shape = PiWebSharpShape, onClick = { showExportRootfsDialog = false }) {
                    Text(s.cancel)
                }
            },
        )
    }

    val deleteTarget = pendingDeleteEntry
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            shape = PiWebSharpShape,
            containerColor = PiWebPalette.Bg,
            title = { Text(s.settingsDeleteDialogTitle, color = PiWebPalette.Text) },
            text = { Text(fmt(s.settingsDeleteDialogTextFmt, "name" to deleteTarget), color = PiWebPalette.TextMuted) },
            confirmButton = {
                TextButton(
                    shape = PiWebSharpShape,
                    onClick = {
                        pendingDeleteEntry = null
                        scope.launch {
                            container.workspaceTransferManager.deleteWorkspaceEntry(deleteTarget)
                            refreshWorkspaceEntries()
                        }
                    },
                ) {
                    Text(s.delete)
                }
            },
            dismissButton = {
                TextButton(shape = PiWebSharpShape, onClick = { pendingDeleteEntry = null }) {
                    Text(s.cancel)
                }
            },
        )
    }
}

@Composable
private fun SettingsRootfsProgressSection(
    installState: RootfsInstallState,
    exportState: ProotExportState,
    onCopyError: (String) -> Unit,
) {
    val s = LocalAppStrings.current
    when (exportState) {
        is ProotExportState.Running -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = exportState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = PiWebPalette.Text,
                )
            }
        }
        is ProotExportState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = fmt(s.settingsToastExportRootfsFailedFmt, "reason" to exportState.message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(shape = PiWebSharpShape, onClick = { onCopyError(exportState.message) }) {
                    Text(s.wizardCopyError)
                }
            }
        }
        ProotExportState.Idle -> Unit
    }

    when (installState) {
        RootfsInstallState.Idle -> Unit
        is RootfsInstallState.FetchingManifest -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(s.wizardFetchingManifest, style = MaterialTheme.typography.bodySmall, color = PiWebPalette.Text)
            }
        }
        is RootfsInstallState.Downloading -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (installState.totalBytes > 0L) {
                    val fraction = (installState.downloadedBytes.toFloat() / installState.totalBytes.toFloat())
                        .coerceIn(0f, 1f)
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = fmt(
                            s.wizardDownloadProgressFmt,
                            "mode" to (if (installState.resumed) s.wizardResumingDownload else s.wizardDownloading),
                            "done" to "%.1f".format(installState.downloadedBytes / (1024.0 * 1024.0)),
                            "total" to "%.1f".format(installState.totalBytes / (1024.0 * 1024.0)),
                            "percent" to (fraction * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.Text,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = fmt(
                            s.wizardDownloadedUnknownFmt,
                            "done" to "%.1f".format(installState.downloadedBytes / (1024.0 * 1024.0)),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.Text,
                    )
                }
            }
        }
        is RootfsInstallState.Verifying -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(installState.message, style = MaterialTheme.typography.bodySmall, color = PiWebPalette.Text)
            }
        }
        is RootfsInstallState.Extracting -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = fmt(
                        s.wizardExtractingFmt,
                        "stage" to installState.stage,
                        "detail" to installState.detail,
                    ).trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = PiWebPalette.Text,
                )
            }
        }
        is RootfsInstallState.Ready -> {
            Text(
                text = fmt(
                    s.wizardInstallReadyFmt,
                    "version" to installState.meta.rootfsVersion,
                    "node" to installState.meta.nodeVersion,
                    "piWeb" to installState.meta.piWebVersion,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        is RootfsInstallState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = fmt(s.wizardInstallFailedFmt, "message" to installState.message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(shape = PiWebSharpShape, onClick = { onCopyError(installState.message) }) {
                    Text(s.wizardCopyError)
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${"%.1f".format(kb)} KB"
    val mb = kb / 1024.0
    if (mb < 1024.0) return "${"%.2f".format(mb)} MB"
    val gb = mb / 1024.0
    return "${"%.2f".format(gb)} GB"
}
