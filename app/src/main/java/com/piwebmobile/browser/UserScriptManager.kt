// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Single-userscript persistence and default-template manager.
 *
 * - Default template lives in read-only APK asset `assets/userscript/default-user-script.js`
 *   so developers can update it directly while users cannot mutate the template.
 * - User's active script is persisted in `filesDir/userscript/user-script.js` (survives app
 *   restarts and Rootfs updates). Empty script is preserved as empty and never re-seeded.
 */
package com.piwebmobile.browser

import android.content.Context
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class UserScriptManager(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scriptDir = File(appContext.filesDir, "userscript")
    private val scriptFile = File(scriptDir, "user-script.js")

    private val defaultTemplateCache: String by lazy { loadDefaultTemplateFromAsset() }

    private val _scriptContent = MutableStateFlow(loadInitialScript())
    val scriptContent: StateFlow<String> = _scriptContent.asStateFlow()

    private var saveJob: Job? = null

    fun currentScript(): String = _scriptContent.value

    fun defaultTemplate(): String = defaultTemplateCache

    /**
     * Updates the script in memory immediately and persists it to disk with short debounce
     * so every keystroke is safely retained across restarts.
     */
    fun updateScript(newContent: String) {
        if (_scriptContent.value == newContent) return
        _scriptContent.value = newContent
        scheduleSave(newContent)
    }

    /**
     * Flushes the current script synchronously/immediately on IO (e.g., when leaving editor).
     */
    fun flushSave() {
        saveJob?.cancel()
        saveJob = null
        val snapshot = _scriptContent.value
        scope.launch {
            writeScriptToDisk(snapshot)
        }
    }

    /**
     * Restores the script to the fixed read-only developer default template and persists immediately.
     */
    fun resetToDefault(): String {
        val template = defaultTemplateCache
        saveJob?.cancel()
        saveJob = null
        _scriptContent.value = template
        scope.launch {
            writeScriptToDisk(template)
        }
        return template
    }

    private fun scheduleSave(content: String) {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(200L)
            writeScriptToDisk(content)
        }
    }

    private fun loadInitialScript(): String {
        if (scriptFile.isFile) {
            return runCatching {
                scriptFile.readText(StandardCharsets.UTF_8)
            }.getOrElse { defaultTemplateCache }
        }
        val initial = defaultTemplateCache
        scope.launch {
            writeScriptToDisk(initial)
        }
        return initial
    }

    private fun writeScriptToDisk(content: String) {
        runCatching {
            if (!scriptDir.isDirectory) scriptDir.mkdirs()
            val tmp = File(scriptDir, "user-script.js.tmp")
            tmp.writeText(content, StandardCharsets.UTF_8)
            if (!tmp.renameTo(scriptFile)) {
                scriptFile.writeText(content, StandardCharsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun loadDefaultTemplateFromAsset(): String {
        return runCatching {
            appContext.assets.open(DEFAULT_TEMPLATE_ASSET_PATH).bufferedReader(StandardCharsets.UTF_8).use {
                it.readText()
            }
        }.getOrDefault("")
    }

    companion object {
        const val DEFAULT_TEMPLATE_ASSET_PATH = "userscript/default-user-script.js"
    }
}
