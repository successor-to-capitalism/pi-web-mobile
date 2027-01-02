// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Application entry point for Pi-Web Mobile.
 *
 * Responsibilities:
 * - Initializes the process-wide [AppContainer] dependency graph.
 * - Restores persisted language preference into [AppI18n] in the main process only
 *   (avoiding DataStore file I/O inside GeckoView isolated child processes).
 * - Forwards Android [onTrimMemory] pressure signals to [AppContainer.webTabManager]
 *   so inactive GeckoSessions are hibernated only under critical memory pressure.
 */
package com.piwebmobile.app

import android.app.Application
import android.content.res.Configuration
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.ui.theme.AppThemeHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PiWebMobileApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        AppI18n.refreshSystemLocale()
        container = AppContainer(this)
        if (isMainProcess()) {
            appScope.launch {
                runCatching {
                    val settings = container.preferencesStore.currentSettings()
                    AppI18n.setLanguageTag(settings.languageTag)
                    AppThemeHolder.setPreference(
                        id = settings.themePreference,
                        markExplicit = settings.hasExplicitThemePreference,
                    )
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppI18n.refreshSystemLocale()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.webTabManager.onTrimMemory(level)
        }
    }

    private fun isMainProcess(): Boolean {
        val current = runCatching { getProcessName() }.getOrNull()
        return current == null || current == packageName
    }
}
