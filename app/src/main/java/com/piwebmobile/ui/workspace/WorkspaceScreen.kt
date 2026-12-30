/**
 * Main workspace shell coordinating the GeckoView multi-tab Pi-Web workspace, native terminal,
 * settings/file bridge, adaptive split-screen (landscape/tablet draggable divider),
 * live engine/auth diagnostics when warming up, and back-button handling.
 */
package com.piwebmobile.ui.workspace

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.browser.DownloadEvent
import com.piwebmobile.browser.WebAuthState
import com.piwebmobile.browser.WebTabUiState
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.engine.RootAuditState
import com.piwebmobile.ui.settings.SettingsScreen
import com.piwebmobile.ui.terminal.TerminalScreen
import kotlinx.coroutines.launch

private enum class WorkspaceSection {
    SPLIT,
    WEB,
    TERMINAL,
    SETTINGS,
}

@Composable
fun WorkspaceScreen(
    container: AppContainer,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val engineStatus by EngineStateHolder.status.collectAsState()
    val authState by container.geckoRuntimeHolder.authState.collectAsState()
    val tabSnapshot by container.webTabManager.snapshot.collectAsState()
    val activeSession by container.webTabManager.activeSession.collectAsState()
    val rootAudit by container.keepAliveHelper.rootAudit.collectAsState()
    val recentLogs by container.logStore.recentLines.collectAsState()

    val supportsSplitScreen = configuration.screenWidthDp >= 680 ||
        (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && configuration.screenWidthDp >= 580)

    var currentSection by rememberSaveable {
        mutableStateOf(if (supportsSplitScreen) WorkspaceSection.SPLIT else WorkspaceSection.WEB)
    }
    var openKeepAliveDirectly by rememberSaveable { mutableStateOf(false) }
    var splitRatio by rememberSaveable { mutableFloatStateOf(0.58f) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    // Fall back from SPLIT when rotating back to narrow portrait screen
    LaunchedEffect(supportsSplitScreen) {
        if (!supportsSplitScreen && currentSection == WorkspaceSection.SPLIT) {
            currentSection = WorkspaceSection.WEB
        }
    }

    // Trigger silent HttpOnly cookie authentication as soon as the engine reports RUNNING
    LaunchedEffect(engineStatus.phase) {
        if (engineStatus.phase == EnginePhase.RUNNING) {
            val result = container.geckoRuntimeHolder.ensureAuthenticated()
            if (result.isSuccess) {
                container.webTabManager.initializeAndLoadAfterAuth()
            }
        } else if (engineStatus.phase == EnginePhase.STOPPED) {
            container.geckoRuntimeHolder.resetAuthState()
        }
    }

    // Surface download events in Snackbar
    LaunchedEffect(Unit) {
        container.webDownloadManager.events.collect { event ->
            when (event) {
                is DownloadEvent.Started ->
                    snackbarHostState.showSnackbar("正在下载 ${event.fileName}...")

                is DownloadEvent.Completed ->
                    snackbarHostState.showSnackbar("已保存：${event.locationDescription}")

                is DownloadEvent.Failed ->
                    snackbarHostState.showSnackbar("下载失败 (${event.fileName})：${event.reason}")
            }
        }
    }

    // Listen to Pi-Web official `pi-web:session-row-contextmenu` for "Open in New Tab" enhancement
    LaunchedEffect(Unit) {
        container.geckoRuntimeHolder.sessionRowMenuEvents.collect { evt ->
            val label = evt.name.ifBlank { evt.id.take(8) }
            val result = snackbarHostState.showSnackbar(
                message = "会话：$label",
                actionLabel = "在新标签页打开",
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                container.webTabManager.openPiSessionInNewTab(evt.id, evt.name)
                if (currentSection != WorkspaceSection.SPLIT) {
                    currentSection = WorkspaceSection.WEB
                }
            }
        }
    }

    // Android Back key: navigate inside GeckoSession first; double-back moves to background without stopping engine
    BackHandler {
        if (currentSection == WorkspaceSection.TERMINAL || currentSection == WorkspaceSection.SETTINGS) {
            currentSection = if (supportsSplitScreen) WorkspaceSection.SPLIT else WorkspaceSection.WEB
            return@BackHandler
        }
        if (container.webTabManager.goBackActiveTab()) {
            return@BackHandler
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2_000L) {
            (context as? Activity)?.moveTaskToBack(true)
        } else {
            lastBackPressMs = now
            Toast.makeText(context, "再按一次退至后台（Pi-Web 引擎保持运行）", Toast.LENGTH_SHORT).show()
        }
    }

    val isReadyForWeb = engineStatus.phase == EnginePhase.RUNNING && authState is WebAuthState.Authenticated

    val webPaneContent: @Composable (Modifier) -> Unit = { paneModifier ->
        Column(modifier = paneModifier.fillMaxSize()) {
            AnimatedVisibility(visible = rootAudit.state == RootAuditState.PERSISTENT_ROOT_DETECTED) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "安全警告：检测到本 App 仍持有永久 Root 授权，请尽快撤销！",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                openKeepAliveDirectly = true
                                currentSection = WorkspaceSection.SETTINGS
                            },
                        ) {
                            Text("去撤销")
                        }
                    }
                }
            }

            EngineWakeupBanner(
                visible = !isReadyForWeb,
                enginePhase = engineStatus.phase,
                engineDetail = engineStatus.detail,
                authState = authState,
                onRetryAuth = {
                    scope.launch {
                        val r = container.geckoRuntimeHolder.ensureAuthenticated(forceRefresh = true)
                        if (r.isSuccess) {
                            container.webTabManager.initializeAndLoadAfterAuth()
                        }
                    }
                },
                onStartEngine = { EngineService.start(context) },
            )

            WebTabStrip(
                tabs = tabSnapshot.tabs,
                activeTabId = tabSnapshot.activeTabId,
                onSelectTab = { container.webTabManager.selectTab(it) },
                onCloseTab = { container.webTabManager.closeTab(it) },
                onNewTab = { container.webTabManager.createTab() },
                onReload = { container.webTabManager.reloadActiveTab() },
                onCopyUrl = {
                    val url = container.webTabManager.activeTabUrl()
                    if (!url.isNullOrBlank()) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Pi-Web URL", url))
                        Toast.makeText(context, "已复制 URL", Toast.LENGTH_SHORT).show()
                    }
                },
            )

            if (isReadyForWeb) {
                val activeUi = tabSnapshot.activeTab
                PiGeckoTabView(
                    session = activeSession,
                    isLoading = activeUi?.isLoading == true,
                    progress = activeUi?.progress ?: 0,
                    promptController = container.webTabManager.promptController,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SelectionContainer {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "正在准备 Pi-Web 本地工作区",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "引擎：${engineStatus.phase} · ${engineStatus.detail}\n鉴权：$authState",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { EngineService.restart(context) }) {
                                    Text("重启引擎")
                                }
                                Button(
                                    enabled = engineStatus.phase == EnginePhase.RUNNING,
                                    onClick = {
                                        scope.launch {
                                            val r = container.geckoRuntimeHolder.ensureAuthenticated(forceRefresh = true)
                                            if (r.isSuccess) {
                                                container.webTabManager.initializeAndLoadAfterAuth()
                                            }
                                        }
                                    },
                                ) {
                                    Text("重试鉴权")
                                }
                            }
                            if (recentLogs.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = recentLogs.takeLast(10).joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!supportsSplitScreen) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentSection == WorkspaceSection.WEB,
                        onClick = { currentSection = WorkspaceSection.WEB },
                        icon = { Icon(Icons.Default.Language, contentDescription = "Pi-Web") },
                        label = { Text("Pi-Web (${tabSnapshot.tabs.size.coerceAtLeast(1)})") },
                    )
                    NavigationBarItem(
                        selected = currentSection == WorkspaceSection.TERMINAL,
                        onClick = { currentSection = WorkspaceSection.TERMINAL },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = "终端") },
                        label = { Text("终端") },
                    )
                    NavigationBarItem(
                        selected = currentSection == WorkspaceSection.SETTINGS,
                        onClick = { currentSection = WorkspaceSection.SETTINGS },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "文件/设置") },
                        label = { Text("文件/设置") },
                    )
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (supportsSplitScreen) {
                NavigationRail {
                    NavigationRailItem(
                        selected = currentSection == WorkspaceSection.SPLIT,
                        onClick = { currentSection = WorkspaceSection.SPLIT },
                        icon = { Icon(Icons.Default.ViewSidebar, contentDescription = "分屏") },
                        label = { Text("分屏") },
                    )
                    NavigationRailItem(
                        selected = currentSection == WorkspaceSection.WEB,
                        onClick = { currentSection = WorkspaceSection.WEB },
                        icon = { Icon(Icons.Default.Language, contentDescription = "Pi-Web") },
                        label = { Text("Web") },
                    )
                    NavigationRailItem(
                        selected = currentSection == WorkspaceSection.TERMINAL,
                        onClick = { currentSection = WorkspaceSection.TERMINAL },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = "终端") },
                        label = { Text("终端") },
                    )
                    NavigationRailItem(
                        selected = currentSection == WorkspaceSection.SETTINGS,
                        onClick = { currentSection = WorkspaceSection.SETTINGS },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "设置") },
                        label = { Text("设置") },
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (currentSection) {
                    WorkspaceSection.SPLIT -> {
                        val density = LocalDensity.current
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                            Row(modifier = Modifier.fillMaxSize()) {
                                webPaneContent(Modifier.weight(splitRatio))

                                // Draggable vertical splitter between Pi-Web (left) and Native Terminal (right)
                                Box(
                                    modifier = Modifier
                                        .width(12.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .pointerInput(totalWidthPx) {
                                            detectHorizontalDragGestures { change, dragAmount ->
                                                change.consume()
                                                val deltaRatio = dragAmount / totalWidthPx
                                                splitRatio = (splitRatio + deltaRatio).coerceIn(0.25f, 0.75f)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(44.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.outline,
                                                shape = RoundedCornerShape(2.dp),
                                            ),
                                    )
                                }

                                TerminalScreen(
                                    container = container,
                                    modifier = Modifier.weight(1f - splitRatio),
                                )
                            }
                        }
                    }

                    WorkspaceSection.WEB -> {
                        webPaneContent(Modifier.fillMaxSize())
                    }

                    WorkspaceSection.TERMINAL -> {
                        TerminalScreen(
                            container = container,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    WorkspaceSection.SETTINGS -> {
                        SettingsScreen(
                            container = container,
                            openKeepAliveInitially = openKeepAliveDirectly,
                            onBackToWeb = {
                                openKeepAliveDirectly = false
                                currentSection = if (supportsSplitScreen) {
                                    WorkspaceSection.SPLIT
                                } else {
                                    WorkspaceSection.WEB
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineWakeupBanner(
    visible: Boolean,
    enginePhase: EnginePhase,
    engineDetail: String,
    authState: WebAuthState,
    onRetryAuth: () -> Unit,
    onStartEngine: () -> Unit,
) {
    AnimatedVisibility(visible = visible) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val statusText = when {
                        enginePhase != EnginePhase.RUNNING ->
                            "引擎唤醒中：$engineDetail"

                        authState is WebAuthState.Authenticating ->
                            "正在完成无感安全鉴权..."

                        authState is WebAuthState.Failed ->
                            "鉴权失败：${authState.message}"

                        else -> "正在连接本地 Pi-Web..."
                    }
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (authState is WebAuthState.Failed) {
                        Button(onClick = onRetryAuth) {
                            Text("重试")
                        }
                    } else if (enginePhase == EnginePhase.STOPPED || enginePhase == EnginePhase.ERROR) {
                        Button(onClick = onStartEngine) {
                            Text("启动")
                        }
                    }
                }
                if (enginePhase == EnginePhase.STARTING ||
                    enginePhase == EnginePhase.RECOVERING ||
                    authState is WebAuthState.Authenticating
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun WebTabStrip(
    tabs: List<WebTabUiState>,
    activeTabId: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onReload: () -> Unit,
    onCopyUrl: () -> Unit,
) {
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = tab.id == activeTabId
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTab(tab.id) },
                        label = {
                            Text(
                                text = tab.title.ifBlank { "Tab ${index + 1}" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { onCloseTab(tab.id) },
                                modifier = Modifier.size(18.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "关闭标签页",
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))
            IconButton(onClick = onNewTab, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Add, contentDescription = "新建标签页")
            }
            IconButton(onClick = onReload, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
            IconButton(onClick = onCopyUrl, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.ContentCopy, contentDescription = "复制 URL")
            }
        }
    }
}
