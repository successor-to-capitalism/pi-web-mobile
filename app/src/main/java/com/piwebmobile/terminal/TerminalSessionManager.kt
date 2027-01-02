// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Manages the permanent read-only `Engine Logs` tab and unbounded independent PRoot Debian
 * Bash sessions (`/workspace`), decoupled from [EngineService] and `pi-web` lifecycle.
 *
 * Handles PTY session spawning via Termux [TerminalSession], modifier key states (`CTRL`/`ALT`),
 * pinch font scaling, clipboard copy/paste, and `kill(-pgid)` cleanup on tab close.
 */
package com.piwebmobile.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.piwebmobile.data.PreferencesStore
import com.piwebmobile.engine.EngineLogStore
import com.piwebmobile.engine.PdnProotRuntime
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import id.or.oo.pr.engine.PtyNative
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TerminalTabKind {
    ENGINE_LOGS,
    BASH_SHELL,
}

enum class ModifierState {
    OFF,
    ARMED,
    LOCKED,
}

data class TerminalTabUiState(
    val id: String,
    val title: String,
    val kind: TerminalTabKind,
    val isRunning: Boolean,
)

data class TerminalPoolSnapshot(
    val tabs: List<TerminalTabUiState> = emptyList(),
    val activeTabId: String = ENGINE_LOGS_TAB_ID,
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val ctrlState: ModifierState = ModifierState.OFF,
    val altState: ModifierState = ModifierState.OFF,
) {
    val activeTab: TerminalTabUiState?
        get() = tabs.firstOrNull { it.id == activeTabId }

    companion object {
        const val ENGINE_LOGS_TAB_ID = "engine-logs"
        const val DEFAULT_FONT_SIZE_SP = 13
    }
}

private class ManagedTerminalTab(
    val id: String,
    var title: String,
    val kind: TerminalTabKind,
    var session: TerminalSession,
    var running: Boolean = true,
) {
    fun toUiState(): TerminalTabUiState = TerminalTabUiState(
        id = id,
        title = title,
        kind = kind,
        isRunning = running,
    )
}

/**
 * Manages the permanent Engine Logs terminal tab and an unbounded pool of
 * independent PRoot Debian Bash shell sessions (working directory `/workspace`).
 *
 * Bash sessions launch `libpdn.so login debian-pi` directly and are completely
 * independent of EngineService / pi-web lifecycle.
 */
class TerminalSessionManager(
    context: Context,
    private val prootRuntime: PdnProotRuntime,
    private val preferencesStore: PreferencesStore,
    private val logStore: EngineLogStore,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val tabs = mutableListOf<ManagedTerminalTab>()
    private val bashCounter = AtomicInteger(0)
    private var activeTabId: String = TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID
    private var fontSizeSp: Int = TerminalPoolSnapshot.DEFAULT_FONT_SIZE_SP
    private var ctrlState: ModifierState = ModifierState.OFF
    private var altState: ModifierState = ModifierState.OFF
    private var engineLogsSeeded = false
    private var initialized = false

    @Volatile
    private var onScreenUpdateCallback: ((TerminalSession) -> Unit)? = null

    private val _snapshot = MutableStateFlow(TerminalPoolSnapshot())
    val snapshot: StateFlow<TerminalPoolSnapshot> = _snapshot.asStateFlow()

    private val _activeSession = MutableStateFlow<TerminalSession?>(null)
    val activeSession: StateFlow<TerminalSession?> = _activeSession.asStateFlow()

    private val sessionClient = object : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession) {
            onScreenUpdateCallback?.invoke(changedSession)
        }

        override fun onTitleChanged(changedSession: TerminalSession) {
            val tab = tabs.firstOrNull { it.session === changedSession } ?: return
            if (tab.kind == TerminalTabKind.BASH_SHELL) {
                val newTitle = changedSession.title?.trim()
                if (!newTitle.isNullOrBlank()) {
                    tab.title = newTitle.take(24)
                    emitSnapshot()
                }
            }
        }

        override fun onSessionFinished(finishedSession: TerminalSession) {
            val tab = tabs.firstOrNull { it.session === finishedSession } ?: return
            tab.running = false
            emitSnapshot()
            onScreenUpdateCallback?.invoke(finishedSession)
        }

        override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
            if (text.isNullOrEmpty()) return
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Pi-Web Terminal", text))
        }

        override fun onPasteTextFromClipboard(session: TerminalSession?) {
            pasteFromClipboard()
        }

        override fun onBell(session: TerminalSession) = Unit

        override fun onColorsChanged(session: TerminalSession) {
            onScreenUpdateCallback?.invoke(session)
        }

        override fun onTerminalCursorStateChange(state: Boolean) = Unit

        override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

        override fun logError(tag: String?, message: String?) {
            Log.e(tag ?: TAG, message.orEmpty())
        }

        override fun logWarn(tag: String?, message: String?) {
            Log.w(tag ?: TAG, message.orEmpty())
        }

        override fun logInfo(tag: String?, message: String?) {
            Log.i(tag ?: TAG, message.orEmpty())
        }

        override fun logDebug(tag: String?, message: String?) {
            Log.d(tag ?: TAG, message.orEmpty())
        }

        override fun logVerbose(tag: String?, message: String?) {
            Log.v(tag ?: TAG, message.orEmpty())
        }

        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
            Log.e(tag ?: TAG, message.orEmpty(), e)
        }

        override fun logStackTrace(tag: String?, e: Exception?) {
            Log.e(tag ?: TAG, "Terminal error", e)
        }
    }

    init {
        scope.launch {
            logStore.rawStream.collect { bytes ->
                if (bytes.isEmpty()) return@collect
                mainHandler.post {
                    appendToEngineLogsEmulator(bytes)
                }
            }
        }
    }

    fun setScreenUpdateCallback(callback: ((TerminalSession) -> Unit)?) {
        onScreenUpdateCallback = callback
    }

    fun ensureInitialized() {
        runOnMain {
            if (initialized) return@runOnMain
            initialized = true
            val logsSession = createEngineLogsSession()
            val logsTab = ManagedTerminalTab(
                id = TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID,
                title = "Engine Logs",
                kind = TerminalTabKind.ENGINE_LOGS,
                session = logsSession,
                running = true,
            )
            tabs.add(logsTab)
            activeTabId = logsTab.id
            _activeSession.value = logsSession
            emitSnapshot()
        }
    }

    /**
     * Called by TerminalViewClient.onEmulatorSet() on Main thread once the view measures
     * and initializes the session's TerminalEmulator.
     */
    fun onEmulatorReady(session: TerminalSession?) {
        val logsTab = tabs.firstOrNull { it.id == TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID } ?: return
        if (session === logsTab.session && !engineLogsSeeded) {
            engineLogsSeeded = true
            val header = "\u001b[1;36m=== Pi-Web Engine Logs (read-only) ===\u001b[0m\r\n"
                .toByteArray(StandardCharsets.UTF_8)
            appendToEngineLogsEmulator(header)
            val snapshot = logStore.snapshotRawBytes()
            if (snapshot.isNotEmpty()) {
                appendToEngineLogsEmulator(snapshot)
            }
        }
    }

    /**
     * Creates a new independent Debian Bookworm Bash shell in `/workspace`.
     *
     * IMPORTANT: `TerminalSession` constructs `new Handler()` internally (no Looper arg),
     * so `TerminalSession(...)` MUST be instantiated on the Main thread; creating it on
     * `Dispatchers.IO` binds `mMainThreadHandler` to a non-looping worker Looper or throws,
     * leaving the terminal screen completely black and unresponsive.
     */
    fun createBashSession() {
        scope.launch {
            val launchPrep = runCatching {
                val extraEnv = runCatching {
                    preferencesStore.currentSettings().proxy.toEnvironmentMap()
                }.getOrDefault(emptyMap())
                val builder = prootRuntime.buildInteractiveShellProcess(extraEnv = extraEnv)
                val cmdList = builder.command()
                val shellPath = cmdList.first()
                val args = cmdList.toTypedArray()
                val env = builder.environment().entries.map { "${it.key}=${it.value}" }.toTypedArray()
                val cwd = (builder.directory() ?: appContext.filesDir).absolutePath
                Quad(shellPath, cwd, args, env)
            }

            mainHandler.post {
                ensureInitialized()
                launchPrep.onSuccess { (shellPath, cwd, args, env) ->
                    runCatching {
                        TerminalSession(
                            shellPath,
                            cwd,
                            args,
                            env,
                            TerminalEmulator.DEFAULT_TERMINAL_TRANSCRIPT_ROWS,
                            sessionClient,
                        )
                    }.onSuccess { session ->
                        val index = bashCounter.incrementAndGet()
                        val tab = ManagedTerminalTab(
                            id = UUID.randomUUID().toString(),
                            title = "Bash $index",
                            kind = TerminalTabKind.BASH_SHELL,
                            session = session,
                            running = true,
                        )
                        tabs.add(tab)
                        activeTabId = tab.id
                        _activeSession.value = session
                        emitSnapshot()
                    }.onFailure { err ->
                        logStore.appendHostLog("Unable to start Bash session: ${err.message ?: err}")
                    }
                }.onFailure { err ->
                    logStore.appendHostLog("Unable to prepare Bash process: ${err.message ?: err}")
                }
            }
        }
    }

    private data class Quad(
        val shellPath: String,
        val cwd: String,
        val args: Array<String>,
        val env: Array<String>,
    )

    fun selectTab(tabId: String) {
        runOnMain {
            val target = tabs.firstOrNull { it.id == tabId } ?: return@runOnMain
            activeTabId = target.id
            _activeSession.value = target.session
            emitSnapshot()
        }
    }

    fun closeTab(tabId: String) {
        if (tabId == TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID) return
        runOnMain {
            val index = tabs.indexOfFirst { it.id == tabId }
            if (index < 0) return@runOnMain
            val removed = tabs.removeAt(index)
            terminateSessionAsync(removed.session)

            if (activeTabId == tabId) {
                val nextIndex = (index - 1).coerceAtLeast(0).coerceAtMost(tabs.lastIndex)
                val nextTab = tabs[nextIndex]
                activeTabId = nextTab.id
                _activeSession.value = nextTab.session
            }
            emitSnapshot()
        }
    }

    /**
     * Closes and terminates all interactive PRoot Bash sessions so exclusive rootfs operations
     * (such as `pdn backup`) can acquire the rootfs flock without `operation_busy` conflicts.
     */
    suspend fun closeAllBashSessionsAndWait() {
        val sessionsToStop = withContext(Dispatchers.Main) {
            val bashTabs = tabs.filter { it.kind == TerminalTabKind.BASH_SHELL }
            if (bashTabs.isEmpty()) return@withContext emptyList<TerminalSession>()
            tabs.removeAll { it.kind == TerminalTabKind.BASH_SHELL }
            val logsTab = tabs.firstOrNull { it.id == TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID }
            if (logsTab != null && tabs.none { it.id == activeTabId }) {
                activeTabId = logsTab.id
                _activeSession.value = logsTab.session
            }
            emitSnapshot()
            bashTabs.map { it.session }
        }
        if (sessionsToStop.isEmpty()) return

        withContext(Dispatchers.IO) {
            sessionsToStop.forEach { session ->
                val pid = session.pid
                if (pid > 1) {
                    runCatching { PtyNative.signal(pid, 15) }
                }
            }
            delay(450L)
            sessionsToStop.forEach { session ->
                val pid = session.pid
                if (pid > 1 && session.isRunning) {
                    PdnProotRuntime.terminateTracedChildren(pid, android.system.OsConstants.SIGKILL)
                    runCatching { PtyNative.signal(pid, 9) }
                }
                runCatching { session.finishIfRunning() }
            }
            delay(200L)
        }
    }

    fun isActiveTabReadOnly(): Boolean {
        return activeTabId == TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID
    }

    fun copyEngineLogsToClipboard(): Boolean {
        val rawLines = logStore.recentLines.value
        if (rawLines.isEmpty()) return false
        val cleaned = rawLines
            .joinToString("\n") { ANSI_ESCAPE_REGEX.replace(it, "") }
            .trim()
        if (cleaned.isEmpty()) return false
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        cm.setPrimaryClip(ClipData.newPlainText("Pi-Web Engine Logs", cleaned))
        return true
    }

    fun pasteFromClipboard() {
        runOnMain {
            if (isActiveTabReadOnly()) return@runOnMain
            val session = _activeSession.value ?: return@runOnMain
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runOnMain
            val clip = cm.primaryClip ?: return@runOnMain
            if (clip.itemCount == 0) return@runOnMain
            val text = clip.getItemAt(0).coerceToText(appContext)?.toString() ?: return@runOnMain
            if (text.isNotEmpty()) {
                session.write(text)
            }
        }
    }

    fun clearActiveScreen() {
        runOnMain {
            val session = _activeSession.value ?: return@runOnMain
            if (isActiveTabReadOnly()) {
                logStore.clear()
                val ris = "\u001bc\u001b[1;36m=== Engine Logs Cleared ===\u001b[0m\r\n"
                    .toByteArray(StandardCharsets.UTF_8)
                session.emulator?.append(ris, ris.size)
                onScreenUpdateCallback?.invoke(session)
            } else {
                // Send Ctrl+L to Bash and clear scrollback buffer
                session.write("\u000c")
            }
        }
    }

    fun sendRawBytes(bytes: ByteArray) {
        runOnMain {
            if (isActiveTabReadOnly()) return@runOnMain
            _activeSession.value?.write(bytes, 0, bytes.size)
        }
    }

    fun sendText(text: String) {
        runOnMain {
            if (isActiveTabReadOnly()) return@runOnMain
            val session = _activeSession.value ?: return@runOnMain
            val ctrl = consumeControlModifier()
            val alt = consumeAltModifier()
            if (!ctrl && !alt) {
                session.write(text)
                return@runOnMain
            }
            for (ch in text) {
                val codePoint = ch.code
                val effective = if (ctrl) applyControlModifier(codePoint) else codePoint
                session.writeCodePoint(alt, effective)
            }
        }
    }

    fun toggleCtrl(lock: Boolean = false) {
        runOnMain {
            ctrlState = when {
                lock -> if (ctrlState == ModifierState.LOCKED) ModifierState.OFF else ModifierState.LOCKED
                ctrlState == ModifierState.OFF -> ModifierState.ARMED
                else -> ModifierState.OFF
            }
            emitSnapshot()
        }
    }

    fun toggleAlt(lock: Boolean = false) {
        runOnMain {
            altState = when {
                lock -> if (altState == ModifierState.LOCKED) ModifierState.OFF else ModifierState.LOCKED
                altState == ModifierState.OFF -> ModifierState.ARMED
                else -> ModifierState.OFF
            }
            emitSnapshot()
        }
    }

    fun readAndConsumeControlKey(): Boolean {
        val current = ctrlState
        if (current == ModifierState.ARMED) {
            ctrlState = ModifierState.OFF
            emitSnapshot()
        }
        return current != ModifierState.OFF
    }

    fun readAndConsumeAltKey(): Boolean {
        val current = altState
        if (current == ModifierState.ARMED) {
            altState = ModifierState.OFF
            emitSnapshot()
        }
        return current != ModifierState.OFF
    }

    fun adjustFontSize(deltaSp: Int): Int {
        val updated = (fontSizeSp + deltaSp).coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        if (updated != fontSizeSp) {
            fontSizeSp = updated
            emitSnapshot()
        }
        return fontSizeSp
    }

    fun currentFontSizeSp(): Int = fontSizeSp

    private fun consumeControlModifier(): Boolean = readAndConsumeControlKey()

    private fun consumeAltModifier(): Boolean = readAndConsumeAltKey()

    private fun applyControlModifier(codePoint: Int): Int = when {
        codePoint in 'a'.code..'z'.code -> codePoint - 'a'.code + 1
        codePoint in 'A'.code..'Z'.code -> codePoint - 'A'.code + 1
        codePoint == ' '.code || codePoint == '2'.code -> 0
        codePoint == '['.code || codePoint == '3'.code -> 27
        codePoint == '\\'.code || codePoint == '4'.code -> 28
        codePoint == ']'.code || codePoint == '5'.code -> 29
        codePoint == '^'.code || codePoint == '6'.code -> 30
        codePoint == '_'.code || codePoint == '7'.code || codePoint == '/'.code -> 31
        else -> codePoint
    }

    private fun appendToEngineLogsEmulator(bytes: ByteArray) {
        val logsTab = tabs.firstOrNull { it.id == TerminalPoolSnapshot.ENGINE_LOGS_TAB_ID } ?: return
        val emulator = logsTab.session.emulator ?: return
        emulator.append(bytes, bytes.size)
        onScreenUpdateCallback?.invoke(logsTab.session)
    }

    private fun createEngineLogsSession(): TerminalSession {
        // Lightweight idle shell with echo disabled; produces no output so EngineLogStore
        // feeds live redacted ANSI logs directly into TerminalEmulator without touching PRoot.
        val cwd = File(appContext.filesDir.absolutePath).absolutePath
        val args = arrayOf(
            "/system/bin/sh",
            "-c",
            "stty -echo 2>/dev/null; while true; do sleep 3600; done",
        )
        val env = arrayOf(
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "HOME=$cwd",
            "PATH=/system/bin:/system/xbin",
        )
        return TerminalSession(
            "/system/bin/sh",
            cwd,
            args,
            env,
            TerminalEmulator.DEFAULT_TERMINAL_TRANSCRIPT_ROWS,
            sessionClient,
        )
    }

    private fun terminateSessionAsync(session: TerminalSession) {
        val pid = session.pid
        scope.launch {
            if (pid > 1) {
                runCatching { PtyNative.signal(pid, 15) } // SIGTERM to -pgid
                kotlinx.coroutines.delay(400L)
                if (session.isRunning) {
                    PdnProotRuntime.terminateTracedChildren(pid, android.system.OsConstants.SIGKILL)
                    runCatching { PtyNative.signal(pid, 9) } // SIGKILL to -pgid
                }
            }
            runCatching { session.finishIfRunning() }
        }
    }

    private fun emitSnapshot() {
        _snapshot.value = TerminalPoolSnapshot(
            tabs = tabs.map { it.toUiState() },
            activeTabId = activeTabId,
            fontSizeSp = fontSizeSp,
            ctrlState = ctrlState,
            altState = altState,
        )
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val TAG = "PiWebTerminal"
        const val MIN_FONT_SIZE_SP = 8
        const val MAX_FONT_SIZE_SP = 26
        private val ANSI_ESCAPE_REGEX = Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]")
    }
}
