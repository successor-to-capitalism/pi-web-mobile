// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Process-wide manual DI container holding all singleton managers and private storage paths.
 *
 * Directory layout under `filesDir`:
 * - `linux/debian-pi`: PRoot Debian Bookworm ARM64 rootfs
 * - `workspace`: private coding workspace bound to guest `/workspace`
 * - `pi-agent`: Pi agent config & session history bound to `/root/.pi/agent` (survives rootfs updates)
 */
package com.piwebmobile.app

import android.content.Context
import com.piwebmobile.browser.GeckoRuntimeHolder
import com.piwebmobile.browser.UserScriptManager
import com.piwebmobile.browser.WebDownloadManager
import com.piwebmobile.browser.WebPromptController
import com.piwebmobile.browser.WebTabManager
import com.piwebmobile.data.PreferencesStore
import com.piwebmobile.engine.AuthSecretManager
import com.piwebmobile.engine.EngineLogStore
import com.piwebmobile.engine.KeepAliveHelper
import com.piwebmobile.engine.PdnProotRuntime
import com.piwebmobile.engine.RootfsManager
import com.piwebmobile.storage.WorkspaceTransferManager
import com.piwebmobile.terminal.TerminalSessionManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val rootfsBaseDir: File = File(appContext.filesDir, "linux")
    val rootfsDir: File = File(rootfsBaseDir, PdnProotRuntime.ROOTFS_INSTANCE_NAME)
    val workspaceDir: File = File(appContext.filesDir, "workspace")
    val piAgentDir: File = File(appContext.filesDir, "pi-agent")
    val pdnCacheDir: File = File(appContext.cacheDir, "pdn")

    val preferencesStore: PreferencesStore = PreferencesStore(appContext)
    val userScriptManager: UserScriptManager = UserScriptManager(appContext)
    val authSecretManager: AuthSecretManager = AuthSecretManager(appContext)
    val logStore: EngineLogStore = EngineLogStore(authSecretManager)

    val prootRuntime: PdnProotRuntime = PdnProotRuntime(
        context = appContext,
        rootfsBaseDir = rootfsBaseDir,
        workspaceDir = workspaceDir,
        piAgentDir = piAgentDir,
        cacheDir = pdnCacheDir,
    )

    val rootfsManager: RootfsManager = RootfsManager(
        context = appContext,
        runtime = prootRuntime,
        preferencesStore = preferencesStore,
        logStore = logStore,
    )

    val geckoRuntimeHolder: GeckoRuntimeHolder = GeckoRuntimeHolder(
        context = appContext,
        authSecretManager = authSecretManager,
        logStore = logStore,
    )

    val webDownloadManager: WebDownloadManager = WebDownloadManager(
        context = appContext,
        authSecretManager = authSecretManager,
        logStore = logStore,
    )

    val webPromptController: WebPromptController = WebPromptController(
        authSecretManager = authSecretManager,
    )

    val webTabManager: WebTabManager = WebTabManager(
        runtimeHolder = geckoRuntimeHolder,
        preferencesStore = preferencesStore,
        downloadManager = webDownloadManager,
        promptController = webPromptController,
        logStore = logStore,
    )

    val terminalSessionManager: TerminalSessionManager = TerminalSessionManager(
        context = appContext,
        prootRuntime = prootRuntime,
        preferencesStore = preferencesStore,
        logStore = logStore,
    )

    val workspaceTransferManager: WorkspaceTransferManager = WorkspaceTransferManager(
        context = appContext,
        workspaceDir = workspaceDir,
        piAgentDir = piAgentDir,
        logStore = logStore,
        prootRuntime = prootRuntime,
    )

    val keepAliveHelper: KeepAliveHelper = KeepAliveHelper(
        context = appContext,
        logStore = logStore,
    )
}
