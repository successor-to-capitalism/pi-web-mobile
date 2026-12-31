/**
 * Settings & Private Workspace File Bridge screen.
 *
 * Houses language switcher, Keep-Alive Center entry, SAF `/workspace` import/export & deletion,
 * `~/.pi/agent` backup/restore, screen orientation lock, CSS web zoom, container HTTP/HTTPS
 * proxy settings, `@agegr/pi-web@latest` upgrade, and atomic Rootfs updates.
 */
package com.piwebmobile.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.piwebmobile.engine.RootAuditState
import com.piwebmobile.engine.RootfsInstallState
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LANGUAGE_TAG_AUTO
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.storage.WorkspaceEntryInfo
import com.piwebmobile.ui.common.LanguageSelectorCard
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.piWebCardBorder
import com.piwebmobile.ui.theme.piWebCardColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    if (showKeepAliveCenter) {
        KeepAliveCenterScreen(
            container = container,
            onBack = { showKeepAliveCenter = false },
        )
        return
    }

    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val engineStatus by EngineStateHolder.status.collectAsState()
    val installState by container.rootfsManager.state.collectAsState()
    val rootAudit by container.keepAliveHelper.rootAudit.collectAsState()

    var entries by remember { mutableStateOf<List<WorkspaceEntryInfo>>(emptyList()) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var includeCredentialsInBackup by rememberSaveable { mutableStateOf(false) }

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
    var manifestUrlInput by remember(settings?.manifestUrl) {
        mutableStateOf(settings?.manifestUrl.orEmpty())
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
        scope.launch {
            val str = AppI18n.strings()
            busyMessage = str.settingsBusyLocalRootfsUpdate
            runCatching {
                container.rootfsManager.installOrUpdateFromSafUri(
                    uri = uri,
                    onBeforeSwapStopEngine = { EngineService.stop(context) },
                )
            }.onSuccess { meta ->
                showToast(
                    fmt(
                        str.settingsToastRootfsUpdatedFmt,
                        "version" to meta.rootfsVersion,
                        "piWeb" to meta.piWebVersion,
                    ),
                )
                EngineService.start(context)
            }.onFailure {
                showToast(fmt(str.settingsToastRootfsUpdateFailedFmt, "reason" to it.message))
            }
            busyMessage = null
        }
    }

    val isRootfsBusy = installState is RootfsInstallState.FetchingManifest ||
        installState is RootfsInstallState.Downloading ||
        installState is RootfsInstallState.Verifying ||
        installState is RootfsInstallState.Extracting
    val isAnyBusy = busyMessage != null || isRootfsBusy

    SelectionContainer {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(s.settingsTitle, style = MaterialTheme.typography.headlineSmall)

            if (busyMessage != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(PiWebPalette.BgPanel),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(busyMessage!!, style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            // 1. Keep-Alive Center Entry Card (with persistent Root risk alert)
            val hasRootRisk = rootAudit.state == RootAuditState.PERSISTENT_ROOT_DETECTED
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasRootRisk) PiWebPalette.DangerBg else PiWebPalette.Bg,
                    contentColor = if (hasRootRisk) PiWebPalette.Danger else PiWebPalette.Text,
                ),
                border = piWebCardBorder(
                    if (hasRootRisk) PiWebPalette.DangerBorder else PiWebPalette.Border,
                ),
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
                            imageVector = if (hasRootRisk) Icons.Default.Warning else Icons.Default.Security,
                            contentDescription = null,
                        )
                        Text(
                            text = if (hasRootRisk) s.settingsKeepAliveRiskTitle else s.settingsKeepAliveTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = if (hasRootRisk) rootAudit.detail else s.settingsKeepAliveDesc,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = { showKeepAliveCenter = true }) {
                        Text(if (hasRootRisk) s.settingsKeepAliveFixRiskBtn else s.settingsKeepAliveOpenBtn)
                    }
                }
            }

            // 2. Private Workspace File Bridge (Zero MANAGE_EXTERNAL_STORAGE)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.settingsWorkspaceTitle, style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { refreshWorkspaceEntries() }) {
                            Icon(Icons.Default.Refresh, contentDescription = s.cdRefreshWorkspace)
                        }
                    }
                    Text(
                        text = s.settingsWorkspaceDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { importFilesLauncher.launch(arrayOf("*/*")) },
                            enabled = !isAnyBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.settingsImportFiles, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { importArchiveLauncher.launch(arrayOf("*/*")) },
                            enabled = !isAnyBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.settingsImportArchive, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { importFolderLauncher.launch(null) },
                            enabled = !isAnyBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(s.settingsImportFolder, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    HorizontalDivider()

                    if (entries.isEmpty()) {
                        Text(
                            text = s.settingsWorkspaceEmpty,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        entries.forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                    contentDescription = null,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = "${if (entry.isDirectory) s.settingsEntryDirectory else s.settingsEntryFile} · ${formatBytes(entry.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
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

            // 3. Pi-Agent Config & Session Backup/Restore
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(s.settingsAgentBackupTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = s.settingsAgentBackupDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !isAnyBusy,
                            onClick = {
                                val suffix = if (includeCredentialsInBackup) "full" else "no-creds"
                                backupPiAgentLauncher.launch("pi-agent-backup-$suffix.tar.gz")
                            },
                        ) {
                            Text(s.settingsExportBackup)
                        }
                        OutlinedButton(
                            enabled = !isAnyBusy,
                            onClick = { restorePiAgentLauncher.launch(arrayOf("*/*")) },
                        ) {
                            Text(s.settingsRestoreBackup)
                        }
                    }
                }
            }

            // 4. Language Selector (aligned with upstream Pi-Web 7 locales + Follow System)
            LanguageSelectorCard(
                selectedLanguageTag = settings?.languageTag ?: LANGUAGE_TAG_AUTO,
                onSelectLanguageTag = { tag ->
                    AppI18n.setLanguageTag(tag)
                    scope.launch {
                        container.preferencesStore.setLanguageTag(tag)
                    }
                },
            )

            // 5. Screen Orientation & Desktop Web Mode
            val currentOrientationMode = settings?.orientationMode ?: ScreenOrientationMode.FREE
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(s.settingsOrientationTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = s.settingsOrientationDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = PiWebPalette.TextMuted,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(PiWebPalette.BgPanel)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val options = listOf(
                            ScreenOrientationMode.LANDSCAPE to s.settingsOrientationLandscape,
                            ScreenOrientationMode.PORTRAIT to s.settingsOrientationPortrait,
                            ScreenOrientationMode.FREE to s.settingsOrientationFree,
                        )
                        options.forEach { (mode, label) ->
                            val selected = currentOrientationMode == mode
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) PiWebPalette.Bg else Color.Transparent,
                                border = if (selected) {
                                    BorderStroke(1.dp, PiWebPalette.Accent.copy(alpha = 0.5f))
                                } else {
                                    null
                                },
                                shadowElevation = 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        scope.launch {
                                            container.preferencesStore.setOrientationMode(mode)
                                        }
                                    },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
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
                }
            }

            // 6. Web Zoom Control (CSS zoom + 100% viewport height compensation)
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

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(s.settingsZoomTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${activeZoomInt}%",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = PiWebPalette.Accent,
                                ),
                            )
                        }
                        TextButton(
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
                        OutlinedButton(onClick = { submitZoomInput() }) {
                            Text(s.apply)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(75, 85, 100, 115, 125).forEach { preset ->
                            val selected = activeZoomInt == preset
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) PiWebPalette.Accent.copy(alpha = 0.1f) else PiWebPalette.BgPanel,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) PiWebPalette.Accent.copy(alpha = 0.55f) else PiWebPalette.Border,
                                ),
                                shadowElevation = 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { applyZoomValue(preset) },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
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
                }
            }

            // 7. Network Proxy Configuration
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(s.settingsProxyTitle, style = MaterialTheme.typography.titleMedium)
                    DisableSelection {
                        OutlinedTextField(
                            value = httpProxyInput,
                            onValueChange = { httpProxyInput = it },
                            label = { Text("HTTP_PROXY") },
                            placeholder = { Text(s.settingsProxyPlaceholder) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = httpsProxyInput,
                            onValueChange = { httpsProxyInput = it },
                            label = { Text("HTTPS_PROXY") },
                            placeholder = { Text(s.settingsProxyPlaceholder) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = noProxyInput,
                            onValueChange = { noProxyInput = it },
                            label = { Text("NO_PROXY") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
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
                        OutlinedButton(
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
            }

            // 8. Engine Control, Pi-Web Upgrade & Rootfs Atomic Update
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(s.settingsEngineSectionTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = fmt(
                            s.settingsEngineStatusFmt,
                            "phase" to engineStatus.phase,
                            "detail" to engineStatus.detail,
                            "mem" to (engineStatus.memoryMb?.let { " · ${it} MB" }.orEmpty()),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val meta = settings?.rootfsMeta
                    if (meta != null && meta.rootfsVersion.isNotBlank()) {
                        Text(
                            text = "Rootfs: ${meta.rootfsVersion} · Node: ${meta.nodeVersion} · pi-web: ${meta.piWebVersion}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { EngineService.start(context) },
                            enabled = !isAnyBusy,
                        ) { Text(s.start) }
                        OutlinedButton(
                            onClick = { EngineService.restart(context) },
                            enabled = !isAnyBusy,
                        ) { Text(s.restart) }
                        OutlinedButton(
                            onClick = { EngineService.stop(context) },
                            enabled = engineStatus.phase != EnginePhase.STOPPED,
                        ) { Text(s.stop) }
                        OutlinedButton(
                            onClick = { EngineService.probeNow(context) },
                            enabled = engineStatus.phase == EnginePhase.RUNNING,
                        ) { Text(s.wizardAuthSelfCheck) }
                    }

                    HorizontalDivider()

                    Button(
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

                    DisableSelection {
                        OutlinedTextField(
                            value = manifestUrlInput,
                            onValueChange = { manifestUrlInput = it },
                            label = { Text(s.settingsManifestUrlLabel) },
                            singleLine = true,
                            enabled = !isAnyBusy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !isAnyBusy && manifestUrlInput.trim().startsWith("http"),
                            onClick = {
                                scope.launch {
                                    val str = AppI18n.strings()
                                    busyMessage = str.settingsBusyOnlineRootfsUpdate
                                    runCatching {
                                        container.rootfsManager.installOrUpdateFromManifest(
                                            manifestUrl = manifestUrlInput,
                                            onBeforeSwapStopEngine = { EngineService.stop(context) },
                                        )
                                    }.onSuccess { updated ->
                                        showToast(
                                            fmt(str.settingsToastOnlineRootfsOkFmt, "version" to updated.rootfsVersion),
                                        )
                                        EngineService.start(context)
                                    }.onFailure {
                                        showToast(
                                            fmt(str.settingsToastOnlineRootfsFailedFmt, "reason" to it.message),
                                        )
                                    }
                                    busyMessage = null
                                }
                            },
                        ) {
                            Text(s.settingsUpdateRootfsOnline)
                        }
                        OutlinedButton(
                            enabled = !isAnyBusy,
                            onClick = { importLocalRootfsLauncher.launch(arrayOf("*/*")) },
                        ) {
                            Text(s.settingsUpdateRootfsLocal)
                        }
                    }

                    if (engineStatus.phase == EnginePhase.RUNNING) {
                        TextButton(onClick = onBackToWeb) {
                            Text(s.settingsBackToWorkspace)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(64.dp))
        }
    }

    val deleteTarget = pendingDeleteEntry
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text(s.settingsDeleteDialogTitle) },
            text = { Text(fmt(s.settingsDeleteDialogTextFmt, "name" to deleteTarget)) },
            confirmButton = {
                TextButton(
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
                TextButton(onClick = { pendingDeleteEntry = null }) {
                    Text(s.cancel)
                }
            },
        )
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
