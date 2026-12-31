/**
 * Full-screen borderless workspace shell hosting the GeckoView multi-tab Pi-Web workspace,
 * native terminal, settings/file bridge, adaptive split-screen (landscape/tablet draggable divider),
 * live engine/auth diagnostics when warming up, and the crash-isolated bottom-right floating controls.
 */
package com.piwebmobile.ui.workspace

import android.app.Activity
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.zIndex
import com.piwebmobile.app.AppContainer
import com.piwebmobile.browser.DownloadEvent
import com.piwebmobile.browser.WebAuthState
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.engine.RootAuditState
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LocalAppLocale
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.terminal.TerminalTabKind
import com.piwebmobile.ui.settings.SettingsScreen
import com.piwebmobile.ui.terminal.TerminalScreen
import com.piwebmobile.ui.theme.AppThemeHolder
import com.piwebmobile.ui.theme.AppThemePreference
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebSecondaryButtonColors
import kotlinx.coroutines.launch

enum class WorkspaceSection {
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
    val s = LocalAppStrings.current
    val currentLocale = LocalAppLocale.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val engineStatus by EngineStateHolder.status.collectAsState()
    val authState by container.geckoRuntimeHolder.authState.collectAsState()
    val tabSnapshot by container.webTabManager.snapshot.collectAsState()
    val activeSession by container.webTabManager.activeSession.collectAsState()
    val terminalSnapshot by container.terminalSessionManager.snapshot.collectAsState()
    val rootAudit by container.keepAliveHelper.rootAudit.collectAsState()
    val recentLogs by container.logStore.recentLines.collectAsState()
    val appSettings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    var persistedPortraitRatio by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(appSettings?.floatingControlsPortraitRatio) {
        val loaded = appSettings?.floatingControlsPortraitRatio
        if (loaded != null && persistedPortraitRatio == null) {
            persistedPortraitRatio = loaded
        }
    }

    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val supportsSplitScreen = configuration.screenWidthDp >= 680 ||
        (isLandscape && configuration.screenWidthDp >= 580)

    var currentSection by rememberSaveable {
        mutableStateOf(if (supportsSplitScreen) WorkspaceSection.SPLIT else WorkspaceSection.WEB)
    }
    var expandedPanel by remember { mutableStateOf(FloatingPanel.NONE) }
    var openKeepAliveDirectly by rememberSaveable { mutableStateOf(false) }
    var splitRatio by rememberSaveable { mutableFloatStateOf(0.58f) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    // Automatically switch GeckoView webpage to Desktop mode in landscape, Mobile mode in portrait
    LaunchedEffect(isLandscape) {
        container.webTabManager.setDesktopMode(isLandscape)
    }

    // Sync persisted web zoom percentage to all live GeckoView tabs
    LaunchedEffect(appSettings?.webZoomPercent) {
        appSettings?.webZoomPercent?.let { container.webTabManager.setWebZoomPercent(it) }
    }

    // Keep Pi-Web's `pi-locale` aligned with the app's resolved language
    var lastSyncedLocale by remember { mutableStateOf<com.piwebmobile.i18n.AppLocale?>(null) }
    LaunchedEffect(currentLocale) {
        val reload = lastSyncedLocale != null && lastSyncedLocale != currentLocale
        lastSyncedLocale = currentLocale
        container.webTabManager.setWebLocale(currentLocale, reloadIfChanged = reload)
    }

    // Keep Pi-Web's `pi-theme` bidirectionally synced with the app's selected theme template
    val currentThemePref by AppThemeHolder.preference.collectAsState()
    var lastSyncedTheme by remember { mutableStateOf<AppThemePreference?>(null) }
    LaunchedEffect(currentThemePref, appSettings?.hasExplicitThemePreference) {
        val settingsLoaded = appSettings ?: return@LaunchedEffect
        val reload = lastSyncedTheme != null && lastSyncedTheme != currentThemePref
        lastSyncedTheme = currentThemePref
        container.webTabManager.setWebTheme(
            themeId = currentThemePref.id,
            explicit = settingsLoaded.hasExplicitThemePreference || AppThemeHolder.hasExplicitPreference(),
            reloadIfChanged = reload,
        )
    }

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
            val str = AppI18n.strings()
            when (event) {
                is DownloadEvent.Started ->
                    snackbarHostState.showSnackbar(fmt(str.downloadingFmt, "name" to event.fileName))

                is DownloadEvent.Completed ->
                    snackbarHostState.showSnackbar(fmt(str.savedFmt, "location" to event.locationDescription))

                is DownloadEvent.Failed ->
                    snackbarHostState.showSnackbar(
                        fmt(str.downloadFailedFmt, "name" to event.fileName, "reason" to event.reason),
                    )
            }
        }
    }

    // Listen to Pi-Web official `pi-web:session-row-contextmenu` for "Open in New Tab" enhancement
    LaunchedEffect(Unit) {
        container.geckoRuntimeHolder.sessionRowMenuEvents.collect { evt ->
            val str = AppI18n.strings()
            val label = evt.name.ifBlank { evt.id.take(8) }
            val result = snackbarHostState.showSnackbar(
                message = fmt(str.sessionLabelFmt, "label" to label),
                actionLabel = str.openInNewTab,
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

    // Back key: collapse floating panel first -> return from sub-view -> GeckoSession back -> double-back to background
    BackHandler {
        if (expandedPanel != FloatingPanel.NONE) {
            expandedPanel = FloatingPanel.NONE
            return@BackHandler
        }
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
            Toast.makeText(context, AppI18n.strings().pressBackAgainToBackground, Toast.LENGTH_SHORT).show()
        }
    }

    val isReadyForWeb = engineStatus.phase == EnginePhase.RUNNING && authState is WebAuthState.Authenticated

    val webPaneContent: @Composable (Modifier) -> Unit = { paneModifier ->
        Column(
            modifier = paneModifier
                .fillMaxSize()
                .background(PiWebPalette.Bg),
        ) {
            AnimatedVisibility(visible = rootAudit.state == RootAuditState.PERSISTENT_ROOT_DETECTED) {
                Surface(
                    color = PiWebPalette.DangerBg,
                    contentColor = PiWebPalette.Danger,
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
                            text = s.persistentRootBannerWarning,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = {
                                openKeepAliveDirectly = true
                                currentSection = WorkspaceSection.SETTINGS
                            },
                        ) {
                            Text(s.goRevoke)
                        }
                    }
                }
            }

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
                EngineWakeupBanner(
                    visible = true,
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
                                text = s.preparingWorkspaceTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = PiWebPalette.Text,
                            )
                            Text(
                                text = fmt(
                                    s.preparingWorkspaceDetailFmt,
                                    "phase" to engineStatus.phase,
                                    "detail" to engineStatus.detail,
                                    "auth" to authState,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = PiWebPalette.TextMuted,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    shape = PiWebSharpShape,
                                    colors = piWebSecondaryButtonColors(),
                                    onClick = { EngineService.restart(context) },
                                ) {
                                    Text(s.restartEngine)
                                }
                                Button(
                                    shape = PiWebSharpShape,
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
                                    Text(s.retryAuth)
                                }
                            }
                            if (recentLogs.isNotEmpty()) {
                                Surface(
                                    color = PiWebPalette.BgPanel,
                                    shape = PiWebSharpShape,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = recentLogs.takeLast(10).joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PiWebPalette.TextMuted,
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PiWebPalette.Bg),
    ) {
        // Layer 0: Seamless top-to-bottom full-screen content (status bar hidden; swipe from top to reveal)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            when (currentSection) {
                WorkspaceSection.SPLIT -> {
                    val density = LocalDensity.current
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                        Row(modifier = Modifier.fillMaxSize()) {
                            webPaneContent(Modifier.weight(splitRatio))

                            // Subtle modern-white draggable vertical splitter
                            Box(
                                modifier = Modifier
                                    .width(10.dp)
                                    .fillMaxHeight()
                                    .background(PiWebPalette.BgPanel)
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
                                        .width(2.dp)
                                        .height(40.dp)
                                        .background(
                                            color = PiWebPalette.BorderStrong,
                                            shape = PiWebSharpShape,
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

        val terminalExtraKeysVisible =
            (currentSection == WorkspaceSection.TERMINAL || currentSection == WorkspaceSection.SPLIT) &&
                terminalSnapshot.activeTab?.kind == TerminalTabKind.BASH_SHELL
        val floatingExtraBottomOffset = if (terminalExtraKeysVisible) 84.dp else 0.dp
        val userPortraitRatio = persistedPortraitRatio
        val snackbarEstimatedOffsetDp = ((userPortraitRatio ?: 0f) * 600f).dp
        val snackbarBottomOffset = maxOf(snackbarEstimatedOffsetDp, floatingExtraBottomOffset)

        // Layer 1: Snackbar host lifted slightly above the bottom-right floating controls
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 54.dp + snackbarBottomOffset, start = 12.dp, end = 12.dp)
                .zIndex(40f),
        )

        // Layer 2: Crash-isolated bottom-right floating dual controls & menus
        // Render only after DataStore emits initial saved portrait ratio so cold-start never jumps.
        if (userPortraitRatio != null) {
            FloatingWorkspaceControlsOverlay(
                expandedPanel = expandedPanel,
                onChangePanel = { expandedPanel = it },
                currentSection = currentSection,
                supportsSplitScreen = supportsSplitScreen,
                extraBottomPadding = floatingExtraBottomOffset,
                savedPortraitRatio = userPortraitRatio,
                onPersistPortraitRatio = { newRatio ->
                    persistedPortraitRatio = newRatio
                    scope.launch {
                        container.preferencesStore.setFloatingControlsPortraitRatio(newRatio)
                    }
                },
                tabs = tabSnapshot.tabs,
            activeTabId = tabSnapshot.activeTabId,
            onSelectSection = { section ->
                if (section != WorkspaceSection.SETTINGS) {
                    openKeepAliveDirectly = false
                }
                currentSection = section
            },
            onSelectTab = { tabId ->
                container.webTabManager.selectTab(tabId)
                if (currentSection == WorkspaceSection.TERMINAL || currentSection == WorkspaceSection.SETTINGS) {
                    currentSection = if (supportsSplitScreen) WorkspaceSection.SPLIT else WorkspaceSection.WEB
                }
            },
            onRenameTab = { tabId, newName ->
                container.webTabManager.renameTab(tabId, newName)
            },
            onCloseTab = { tabId ->
                container.webTabManager.closeTab(tabId)
            },
            onNewTab = {
                container.webTabManager.createTab()
                if (currentSection != WorkspaceSection.SPLIT) {
                    currentSection = WorkspaceSection.WEB
                }
            },
            onReload = {
                if (isReadyForWeb) {
                    container.webTabManager.reloadActiveTab()
                    if (currentSection == WorkspaceSection.TERMINAL || currentSection == WorkspaceSection.SETTINGS) {
                        currentSection = if (supportsSplitScreen) WorkspaceSection.SPLIT else WorkspaceSection.WEB
                    }
                } else {
                    scope.launch {
                        val r = container.geckoRuntimeHolder.ensureAuthenticated(forceRefresh = true)
                        if (r.isSuccess) {
                            container.webTabManager.initializeAndLoadAfterAuth()
                        }
                    }
                }
            },
            onRestartEngine = {
                EngineService.restart(context)
                Toast.makeText(context, AppI18n.strings().restartingEngineToast, Toast.LENGTH_SHORT).show()
            },
            )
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
    val s = LocalAppStrings.current
    AnimatedVisibility(visible = visible) {
        Surface(
            color = PiWebPalette.BgPanel,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val statusText = when {
                        enginePhase != EnginePhase.RUNNING ->
                            fmt(s.engineWakingUpFmt, "detail" to engineDetail)

                        authState is WebAuthState.Authenticating ->
                            s.silentAuthenticating

                        authState is WebAuthState.Failed ->
                            fmt(s.authFailedFmt, "message" to authState.message)

                        else -> s.connectingLocalPiWeb
                    }
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = PiWebPalette.Text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (authState is WebAuthState.Failed) {
                        Button(
                            shape = PiWebSharpShape,
                            colors = piWebSecondaryButtonColors(),
                            onClick = onRetryAuth,
                        ) {
                            Text(s.retry)
                        }
                    } else if (enginePhase == EnginePhase.STOPPED || enginePhase == EnginePhase.ERROR) {
                        Button(shape = PiWebSharpShape, onClick = onStartEngine) {
                            Text(s.start)
                        }
                    }
                }
                if (enginePhase == EnginePhase.STARTING ||
                    enginePhase == EnginePhase.RECOVERING ||
                    authState is WebAuthState.Authenticating
                ) {
                    LinearProgressIndicator(
                        color = PiWebPalette.Accent,
                        trackColor = PiWebPalette.Border,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
