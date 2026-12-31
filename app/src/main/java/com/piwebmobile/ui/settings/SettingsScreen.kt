/**
 * Settings & Private Workspace File Bridge screen.
 *
 * Houses Keep-Alive Center entry, SAF `/workspace` import/export & deletion, `~/.pi/agent` backup/restore,
 * container HTTP/HTTPS proxy settings, `@agegr/pi-web@latest` upgrade, and atomic Rootfs updates.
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
import com.piwebmobile.storage.WorkspaceEntryInfo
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

/**
 * Full Settings & Private Workspace File Bridge screen (Phase 5):
 * - Private workspace SAF import/export (files, archives, folders) with zero MANAGE_EXTERNAL_STORAGE
 * - Pi-Agent (`~/.pi/agent`) backup & restore with optional credential exclusion
 * - Keep-Alive Center entry with live persistent-root warning indicator
 * - Proxy settings (HTTP_PROXY / HTTPS_PROXY / NO_PROXY)
 * - One-click `pi-web` upgrade and atomic online/offline Rootfs update
 */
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
            busyMessage = "正在导入 ${uris.size} 个文件到 /workspace..."
            runCatching { container.workspaceTransferManager.importFiles(uris) }
                .onSuccess { summary ->
                    showToast("${summary.title}：${summary.filesCount} 个文件 (${formatBytes(summary.bytesProcessed)})")
                    refreshWorkspaceEntries()
                }
                .onFailure { showToast("导入失败：${it.message}") }
            busyMessage = null
        }
    }

    val importArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyMessage = "正在解压项目压缩包到 /workspace..."
            runCatching { container.workspaceTransferManager.importArchiveToWorkspace(uri) }
                .onSuccess { summary ->
                    showToast("${summary.title} -> ${summary.targetDescription} (${summary.filesCount} 文件)")
                    refreshWorkspaceEntries()
                }
                .onFailure { showToast("压缩包导入失败：${it.message}") }
            busyMessage = null
        }
    }

    val importFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyMessage = "正在递归拷贝外部目录到 /workspace..."
            runCatching { container.workspaceTransferManager.importFolderTree(uri) }
                .onSuccess { summary ->
                    showToast("${summary.title} -> ${summary.targetDescription} (${summary.filesCount} 文件)")
                    refreshWorkspaceEntries()
                }
                .onFailure { showToast("目录导入失败：${it.message}") }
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
            busyMessage = "正在打包导出 $entryName (.zip)..."
            runCatching { container.workspaceTransferManager.exportWorkspaceEntryAsZip(entryName, uri) }
                .onSuccess { showToast("${it.title}：${it.filesCount} 文件 (${formatBytes(it.bytesProcessed)})") }
                .onFailure { showToast("导出失败：${it.message}") }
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
            busyMessage = "正在打包导出 $entryName (.tar.gz)..."
            runCatching { container.workspaceTransferManager.exportWorkspaceEntryAsTarGz(entryName, uri) }
                .onSuccess { showToast("${it.title}：${it.filesCount} 文件 (${formatBytes(it.bytesProcessed)})") }
                .onFailure { showToast("导出失败：${it.message}") }
            busyMessage = null
        }
    }

    val backupPiAgentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gzip"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyMessage = "正在备份 ~/.pi/agent..."
            runCatching {
                container.workspaceTransferManager.backupPiAgentConfig(
                    destinationUri = uri,
                    includeCredentials = includeCredentialsInBackup,
                )
            }
                .onSuccess { showToast("${it.title}：${it.filesCount} 文件（${it.targetDescription}）") }
                .onFailure { showToast("备份失败：${it.message}") }
            busyMessage = null
        }
    }

    val restorePiAgentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyMessage = "正在恢复 ~/.pi/agent..."
            runCatching { container.workspaceTransferManager.restorePiAgentConfig(uri) }
                .onSuccess { showToast("${it.title}：${it.filesCount} 文件已恢复") }
                .onFailure { showToast("恢复失败：${it.message}") }
            busyMessage = null
        }
    }

    val importLocalRootfsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyMessage = "正在从本地 .tar.xz 原子更新 Rootfs..."
            runCatching {
                container.rootfsManager.installOrUpdateFromSafUri(
                    uri = uri,
                    onBeforeSwapStopEngine = { EngineService.stop(context) },
                )
            }.onSuccess { meta ->
                showToast("Rootfs 已更新：${meta.rootfsVersion} (pi-web ${meta.piWebVersion})")
                EngineService.start(context)
            }.onFailure {
                showToast("Rootfs 更新失败：${it.message}")
            }
            busyMessage = null
        }
    }

    val isRootfsBusy = installState is RootfsInstallState.FetchingManifest ||
        installState is RootfsInstallState.Downloading ||
        installState is RootfsInstallState.Verifying ||
        installState is RootfsInstallState.Extracting ||
        installState is RootfsInstallState.SmokeTesting
    val isAnyBusy = busyMessage != null || isRootfsBusy

    SelectionContainer {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        Text("文件桥、保活与运行设置", style = MaterialTheme.typography.headlineSmall)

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
                        text = if (hasRootRisk) "保活中心（检测到常驻 Root 风险！）" else "保活中心（路径 A / B 融合）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = if (hasRootRisk) {
                        rootAudit.detail
                    } else {
                        "配置 Doze 白名单、一键复制外部保活脚本（Thanox / Scene / NoActive 指南）、或执行一次性 Root 解限并自检残余权限。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { showKeepAliveCenter = true }) {
                    Text(if (hasRootRisk) "立即处理 Root 风险" else "进入保活中心")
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
                    Text("私有工作区文件桥（/workspace）", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { refreshWorkspaceEntries() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新工作区列表")
                    }
                }
                Text(
                    text = "工作区隔离在 App 私有目录（不申请所有文件访问权限），通过 Android 系统 SAF 安全导入/导出。",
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
                        Text("导入文件")
                    }
                    OutlinedButton(
                        onClick = { importArchiveLauncher.launch(arrayOf("*/*")) },
                        enabled = !isAnyBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导入压缩包")
                    }
                    OutlinedButton(
                        onClick = { importFolderLauncher.launch(null) },
                        enabled = !isAnyBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导入目录")
                    }
                }

                HorizontalDivider()

                if (entries.isEmpty()) {
                    Text(
                        text = "/workspace 当前为空。点击上方按钮导入文件、项目压缩包（.zip / .tar.gz）或外部文件夹。",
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
                                    text = "${if (entry.isDirectory) "目录" else "文件"} · ${formatBytes(entry.sizeBytes)}",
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
                                            busyMessage = "正在导出 ${entry.name} 到 Downloads/..."
                                            runCatching {
                                                container.workspaceTransferManager.exportSingleFileToDownloads(entry.name)
                                            }
                                                .onSuccess { showToast("已导出到 ${it.targetDescription}") }
                                                .onFailure { showToast("导出失败：${it.message}") }
                                            busyMessage = null
                                        }
                                    },
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = "导出到 Downloads")
                                }
                            }
                            IconButton(
                                enabled = !isAnyBusy,
                                onClick = { pendingDeleteEntry = entry.name },
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "删除")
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
                Text("Pi-Agent 配置与会话备份（~/.pi/agent）", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "配置与历史会话独立挂载于 App 私有目录，更新 Rootfs 不会丢失数据。",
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
                        text = "备份时包含凭据 / API Key 文件（默认排除以降低泄露风险）",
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
                        Text("导出备份 (.tar.gz)")
                    }
                    OutlinedButton(
                        enabled = !isAnyBusy,
                        onClick = { restorePiAgentLauncher.launch(arrayOf("*/*")) },
                    ) {
                        Text("从备份恢复")
                    }
                }
            }
        }

        // 4. Screen Orientation & Desktop Web Mode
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
                Text("屏幕方向与网页模式", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "横屏时网页自动切换为电脑版；可在此锁定方向或设为自由旋转。",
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
                        ScreenOrientationMode.LANDSCAPE to "始终横屏",
                        ScreenOrientationMode.PORTRAIT to "始终竖屏",
                        ScreenOrientationMode.FREE to "自由旋转",
                    )
                    options.forEach { (mode, label) ->
                        val selected = currentOrientationMode == mode
                        androidx.compose.material3.Surface(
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

        // 4.5. Web Zoom Control (CSS zoom + 100% viewport height compensation)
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
                    "已调整至允许范围 ${MIN_WEB_ZOOM_PERCENT}%–${MAX_WEB_ZOOM_PERCENT}%",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

        fun submitZoomInput() {
            val parsed = zoomInputText.trim().toIntOrNull()
            if (parsed == null) {
                zoomInputText = activeZoomInt.toString()
                Toast.makeText(context, "请输入 ${MIN_WEB_ZOOM_PERCENT}–${MAX_WEB_ZOOM_PERCENT} 的整数", Toast.LENGTH_SHORT).show()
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
                        Text("网页缩放", style = MaterialTheme.typography.titleMedium)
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
                        Text("重置 100%")
                    }
                }
                Text(
                    text = "等比缩放 Pi-Web 页面内容与排版，实时生效无需刷新。",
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
                            label = { Text("精确百分比") },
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
                        Text("应用")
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

        // 5. Network Proxy Configuration
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = piWebCardColors(),
            border = piWebCardBorder(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("容器网络代理（重启引擎生效）", style = MaterialTheme.typography.titleMedium)
                DisableSelection {
                    OutlinedTextField(
                        value = httpProxyInput,
                        onValueChange = { httpProxyInput = it },
                        label = { Text("HTTP_PROXY") },
                        placeholder = { Text("例如 http://127.0.0.1:7890") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = httpsProxyInput,
                        onValueChange = { httpsProxyInput = it },
                        label = { Text("HTTPS_PROXY") },
                        placeholder = { Text("例如 http://127.0.0.1:7890") },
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
                                showToast("代理配置已保存，正在重启引擎...")
                                EngineService.restart(context)
                            }
                        },
                    ) {
                        Text("保存并重启引擎")
                    }
                    OutlinedButton(
                        onClick = {
                            httpProxyInput = ""
                            httpsProxyInput = ""
                            noProxyInput = "127.0.0.1,localhost"
                            scope.launch {
                                container.preferencesStore.setProxySettings(ProxySettings())
                                showToast("已清空代理设置")
                            }
                        },
                    ) {
                        Text("清空")
                    }
                }
            }
        }

        // 5. Engine Control, Pi-Web Upgrade & Rootfs Atomic Update
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = piWebCardColors(),
            border = piWebCardBorder(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("引擎状态与版本更新", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "引擎：${engineStatus.phase} · ${engineStatus.detail}" +
                        (engineStatus.memoryMb?.let { " · ${it} MB" }.orEmpty()),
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
                    ) { Text("启动") }
                    OutlinedButton(
                        onClick = { EngineService.restart(context) },
                        enabled = !isAnyBusy,
                    ) { Text("重启") }
                    OutlinedButton(
                        onClick = { EngineService.stop(context) },
                        enabled = engineStatus.phase != EnginePhase.STOPPED,
                    ) { Text("停止") }
                    OutlinedButton(
                        onClick = { EngineService.probeNow(context) },
                        enabled = engineStatus.phase == EnginePhase.RUNNING,
                    ) { Text("鉴权自检") }
                }

                HorizontalDivider()

                Button(
                    enabled = !isAnyBusy && container.rootfsManager.isInstalled(),
                    onClick = {
                        scope.launch {
                            busyMessage = "正在通过官方 npmjs 源升级 @agegr/pi-web@latest..."
                            val proxyEnv = container.preferencesStore.currentSettings().proxy.toEnvironmentMap()
                            val smoke = withContext(Dispatchers.IO) {
                                container.prootRuntime.upgradePiWebLatest(
                                    extraEnv = proxyEnv,
                                    onOutputLine = { container.logStore.appendHostLog("[npm] $it") },
                                )
                            }
                            if (smoke.success) {
                                val prev = container.preferencesStore.currentSettings().rootfsMeta
                                container.preferencesStore.saveInstalledRootfsMeta(
                                    InstalledRootfsMeta(
                                        rootfsVersion = prev.rootfsVersion,
                                        piWebVersion = smoke.piWebVersion,
                                        nodeVersion = smoke.nodeVersion,
                                        sha256 = prev.sha256,
                                        installedAtEpochMs = System.currentTimeMillis(),
                                    ),
                                )
                                showToast("pi-web 已升级至 ${smoke.piWebVersion}，正在重启引擎...")
                                EngineService.restart(context)
                            } else {
                                showToast("升级失败：${smoke.errorMessage}")
                            }
                            busyMessage = null
                        }
                    },
                ) {
                    Text("一键升级 @agegr/pi-web@latest")
                }

                DisableSelection {
                    OutlinedTextField(
                        value = manifestUrlInput,
                        onValueChange = { manifestUrlInput = it },
                        label = { Text("Rootfs manifest.json URL") },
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
                                busyMessage = "正在下载校验并原子更新 Rootfs..."
                                runCatching {
                                    container.rootfsManager.installOrUpdateFromManifest(
                                        manifestUrl = manifestUrlInput,
                                        onBeforeSwapStopEngine = { EngineService.stop(context) },
                                    )
                                }.onSuccess { updated ->
                                    showToast("Rootfs 原子更新成功：${updated.rootfsVersion}")
                                    EngineService.start(context)
                                }.onFailure {
                                    showToast("Rootfs 更新失败（已保留旧版本）：${it.message}")
                                }
                                busyMessage = null
                            }
                        },
                    ) {
                        Text("在线更新 Rootfs")
                    }
                    OutlinedButton(
                        enabled = !isAnyBusy,
                        onClick = { importLocalRootfsLauncher.launch(arrayOf("*/*")) },
                    ) {
                        Text("本地 .tar.xz 更新")
                    }
                }

                if (engineStatus.phase == EnginePhase.RUNNING) {
                    TextButton(onClick = onBackToWeb) {
                        Text("返回 Pi-Web 工作区")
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
            title = { Text("确认删除工作区条目？") },
            text = { Text("将永久删除 /workspace/$deleteTarget（不可恢复）。") },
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
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEntry = null }) {
                    Text("取消")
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
