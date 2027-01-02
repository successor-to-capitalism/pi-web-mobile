// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material3.Button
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
import com.piwebmobile.ui.userscript.UserScriptScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class WorkspaceSection {
    SPLIT,
    WEB,
    TERMINAL,
    USER_SCRIPT,
    SETTINGS,
}

@Composable
fun WorkspaceScreen(
    container: AppContainer,
    skipInitialSplash: Boolean = false,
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

    // Keep the single user script synced to built-in official Violentmonkey extension
    val userScriptContent by container.userScriptManager.scriptContent.collectAsState()
    LaunchedEffect(userScriptContent) {
        container.geckoRuntimeHolder.syncUserScript(userScriptContent)
    }

    // Fall back from SPLIT when rotating back to narrow portrait screen
    LaunchedEffect(supportsSplitScreen) {
        if (!supportsSplitScreen && currentSection == WorkspaceSection.SPLIT) {
            currentSection = WorkspaceSection.WEB
        }
    }

    // Trigger silent HttpOnly cookie authentication as soon as the engine reports RUNNING.
    // If the engine was previously stopped (e.g. during Rootfs import/update or manual stop),
    // force-refresh authentication so open GeckoView tabs automatically reload against the new server.
    var sawEngineStopped by remember { mutableStateOf(false) }
    LaunchedEffect(engineStatus.phase) {
        if (engineStatus.phase == EnginePhase.RUNNING) {
            val needsReload = sawEngineStopped
            sawEngineStopped = false
            val result = container.geckoRuntimeHolder.ensureAuthenticated(forceRefresh = needsReload)
            if (result.isSuccess) {
                container.webTabManager.initializeAndLoadAfterAuth()
            }
        } else if (engineStatus.phase == EnginePhase.STOPPED) {
            sawEngineStopped = true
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
        if (currentSection == WorkspaceSection.TERMINAL ||
            currentSection == WorkspaceSection.USER_SCRIPT ||
            currentSection == WorkspaceSection.SETTINGS
        ) {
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
    val activeUi = tabSnapshot.activeTab
    var initialWebBootComplete by rememberSaveable { mutableStateOf(skipInitialSplash) }

    LaunchedEffect(engineStatus.phase) {
        if (engineStatus.phase == EnginePhase.STARTING || engineStatus.phase == EnginePhase.STOPPED) {
            initialWebBootComplete = false
        }
    }

    LaunchedEffect(isReadyForWeb, activeUi?.isLoading, activeUi?.progress) {
        if (isReadyForWeb && activeUi != null && !activeUi.isLoading && activeUi.progress >= 100) {
            initialWebBootComplete = true
        }
    }

    // Hard safety cap so splash always fades out smoothly once engine & auth are ready
    LaunchedEffect(isReadyForWeb) {
        if (isReadyForWeb && !initialWebBootComplete) {
            delay(2_600L)
            initialWebBootComplete = true
        }
    }

    val showStartupSplash = !isReadyForWeb || !initialWebBootComplete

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

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (isReadyForWeb) {
                    PiGeckoTabView(
                        session = activeSession,
                        isLoading = activeUi?.isLoading == true,
                        progress = activeUi?.progress ?: 0,
                        promptController = container.webTabManager.promptController,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Fully-qualified top-level AnimatedVisibility avoids Kotlin @LayoutScopeMarker
                // DSL_SCOPE_VIOLATION against outer ColumnScope.AnimatedVisibility inside BoxScope.
                androidx.compose.animation.AnimatedVisibility(
                    visible = showStartupSplash,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(280)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    WorkspaceSplashView(
                        enginePhase = engineStatus.phase,
                        engineDetail = engineStatus.detail,
                        authState = authState,
                        webLoadProgress = activeUi?.progress ?: 0,
                        onStartEngine = { EngineService.start(context) },
                        onRestartEngine = { EngineService.restart(context) },
                        onRetryAuth = {
                            scope.launch {
                                val r = container.geckoRuntimeHolder.ensureAuthenticated(forceRefresh = true)
                                if (r.isSuccess) {
                                    container.webTabManager.initializeAndLoadAfterAuth()
                                }
                            }
                        },
                    )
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

                WorkspaceSection.USER_SCRIPT -> {
                    UserScriptScreen(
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
                if (currentSection == WorkspaceSection.TERMINAL ||
                    currentSection == WorkspaceSection.USER_SCRIPT ||
                    currentSection == WorkspaceSection.SETTINGS
                ) {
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
                    if (currentSection == WorkspaceSection.TERMINAL ||
                        currentSection == WorkspaceSection.USER_SCRIPT ||
                        currentSection == WorkspaceSection.SETTINGS
                    ) {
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
