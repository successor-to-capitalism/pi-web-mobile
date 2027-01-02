// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Single-activity host for Pi-Web Mobile.
 *
 * Lifecycle behavior:
 * - Requests `POST_NOTIFICATIONS` on Android 13+ (non-blocking).
 * - When Rootfs is already installed on cold start, pre-warms [GeckoRuntimeHolder] on the Main thread,
 *   starts [EngineService], and lands directly in [WorkspaceScreen]; otherwise opens [BootWizardScreen].
 * - Observes persisted screen orientation mode, app language (`AppI18n`), and theme template
 *   (`AppThemeHolder`), providing `LocalAppLocale`, `LocalAppStrings`, `LocalPiWebPalette`, and
 *   RTL/LTR `LocalLayoutDirection` to the Compose tree.
 * - Performs a silent persistent-root risk audit at startup ONLY if the user previously invoked Path B (`su`).
 */
package com.piwebmobile

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.piwebmobile.app.PiWebMobileApp
import com.piwebmobile.data.ScreenOrientationMode
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LocalAppLocale
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.ui.theme.AppThemeHolder
import com.piwebmobile.ui.theme.PiWebMobileTheme
import com.piwebmobile.ui.theme.PiWebPalettes
import com.piwebmobile.ui.wizard.BootWizardScreen
import com.piwebmobile.ui.workspace.WorkspaceScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Service runs regardless; notification visibility is optional on API 33+ */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        hideStatusBarForSeamlessFullscreen()
        requestNotificationPermissionIfNeeded()

        val container = (application as PiWebMobileApp).container
        val rootfsReadyOnBoot = container.rootfsManager.isInstalled()
        if (rootfsReadyOnBoot) {
            // Start cold-launch timing from this UI open when the engine is not already running
            if (EngineStateHolder.status.value.phase != EnginePhase.RUNNING) {
                container.logStore.resetTimer()
                // Clean stale temp files asynchronously on cold boot without blocking UI/engine start
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    container.prootRuntime.cleanupStaleTempFiles()
                }
            }
            // Parallel cold-boot pre-warming: GeckoRuntime + DataStore tabs + EngineService
            container.geckoRuntimeHolder.syncUserScript(container.userScriptManager.currentScript())
            container.webTabManager.preloadPersistedTabs()
            container.geckoRuntimeHolder.getOrCreateRuntime()
            EngineService.start(this)
        }

        // Apply persisted screen orientation lock mode immediately & react to setting changes
        lifecycleScope.launch {
            container.preferencesStore.settingsFlow
                .map { it.orientationMode }
                .distinctUntilChanged()
                .collect { mode ->
                    requestedOrientation = when (mode) {
                        ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        ScreenOrientationMode.FREE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }
        }

        // Apply persisted language preference immediately & react to setting changes
        lifecycleScope.launch {
            container.preferencesStore.settingsFlow
                .map { it.languageTag }
                .distinctUntilChanged()
                .collect { tag ->
                    AppI18n.setLanguageTag(tag)
                }
        }

        // Apply persisted theme template immediately & react to setting changes
        lifecycleScope.launch {
            container.preferencesStore.settingsFlow
                .map { it.themePreference to it.hasExplicitThemePreference }
                .distinctUntilChanged()
                .collect { (themeId, explicit) ->
                    AppThemeHolder.setPreference(themeId, markExplicit = explicit)
                }
        }

        // Silent persistent-root risk check on startup if user previously used Path B one-time su
        // (Path A users never invoke `su` at startup to avoid unexpected Root prompts).
        lifecycleScope.launch {
            val settings = container.preferencesStore.currentSettings()
            if (settings.hasEverUsedOneTimeSu) {
                container.keepAliveHelper.auditPersistentRootGrant()
            }
        }

        setContent {
            val currentLocale by AppI18n.locale.collectAsState()
            val currentStrings by AppI18n.strings.collectAsState()
            val currentThemePref by AppThemeHolder.preference.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val resolvedTokens = PiWebPalettes.tokensFor(currentThemePref, systemDark)
            val layoutDirection = if (currentLocale.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

            var inWorkspace by rememberSaveable { mutableStateOf(rootfsReadyOnBoot) }
            var enteredFromWizard by rememberSaveable { mutableStateOf(false) }

            LaunchedEffect(inWorkspace, resolvedTokens.isDark, resolvedTokens.bg) {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                if (!inWorkspace) {
                    window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                } else {
                    window.setBackgroundDrawable(ColorDrawable(resolvedTokens.bg.toArgb()))
                    controller.isAppearanceLightStatusBars = !resolvedTokens.isDark
                    controller.isAppearanceLightNavigationBars = !resolvedTokens.isDark
                }
            }

            CompositionLocalProvider(
                LocalAppLocale provides currentLocale,
                LocalAppStrings provides currentStrings,
                LocalLayoutDirection provides layoutDirection,
            ) {
                PiWebMobileTheme(themePreference = currentThemePref) {
                    Surface(
                        color = if (inWorkspace) resolvedTokens.bg else androidx.compose.ui.graphics.Color.Black,
                        contentColor = if (inWorkspace) resolvedTokens.text else androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (inWorkspace) {
                            WorkspaceScreen(
                                container = container,
                                skipInitialSplash = enteredFromWizard,
                            )
                        } else {
                            BootWizardScreen(
                                container = container,
                                onReadyContinue = {
                                    enteredFromWizard = true
                                    inWorkspace = true
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppI18n.refreshSystemLocale()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideStatusBarForSeamlessFullscreen()
        }
    }

    private fun hideStatusBarForSeamlessFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
