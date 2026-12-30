/**
 * Native PTY terminal screen embedding Termux [TerminalView] + [ExtraKeysBar].
 *
 * Tracks applied font size in Compose (`appliedTextSizePx`) because `TerminalRenderer.mTextSize`
 * is package-private in `com.termux.view`, and initializes `setTextSize` before `attachSession`.
 */
package com.piwebmobile.ui.terminal

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.piwebmobile.app.AppContainer
import com.piwebmobile.terminal.TerminalTabKind
import com.piwebmobile.ui.theme.PiWebPalette
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlin.math.roundToInt

/**
 * Native PTY terminal panel backed by Termux TerminalView + pdn-engine PRoot Bash sessions.
 *
 * Features:
 * - Permanent read-only `Engine Logs` tab (live ANSI logs from EngineLogStore).
 * - Unbounded user-created Debian Bash sessions in `/workspace` (completely independent of pi-web).
 * - Pinch-to-zoom font scaling, long-press text selection/copy, one-tap paste, clear screen,
 *   and ExtraKeysBar with repeatable keys and CTRL/ALT single-shot or locked modifiers.
 */
@Composable
fun TerminalScreen(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val manager = container.terminalSessionManager
    val snapshot by manager.snapshot.collectAsState()
    val activeSession by manager.activeSession.collectAsState()
    val isRootfsInstalled = remember(snapshot.tabs.size) { container.rootfsManager.isInstalled() }

    var terminalViewRef by remember { mutableStateOf<TerminalView?>(null) }
    var appliedTextSizePx by remember { mutableIntStateOf(-1) }

    LaunchedEffect(Unit) {
        manager.ensureInitialized()
    }

    DisposableEffect(Unit) {
        manager.setScreenUpdateCallback { changedSession ->
            val view = terminalViewRef
            if (view != null && view.currentSession === changedSession) {
                view.onScreenUpdated()
            }
        }
        onDispose {
            manager.setScreenUpdateCallback(null)
            terminalViewRef = null
        }
    }

    val isReadOnly = snapshot.activeTab?.kind == TerminalTabKind.ENGINE_LOGS

    fun spToPx(sp: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        sp.toFloat(),
        context.resources.displayMetrics,
    ).roundToInt().coerceAtLeast(16)

    fun showSoftKeyboard() {
        val view = terminalViewRef ?: return
        view.requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    fun sendKeyCodeWithModifiers(keyCode: Int) {
        val view = terminalViewRef ?: return
        if (isReadOnly) return
        val ctrl = manager.readAndConsumeControlKey()
        val alt = manager.readAndConsumeAltKey()
        var mod = 0
        if (ctrl) mod = mod or KeyHandler.KEYMOD_CTRL
        if (alt) mod = mod or KeyHandler.KEYMOD_ALT
        view.handleKeyCode(keyCode, mod)
    }

    val viewClient = remember(manager) {
        object : TerminalViewClient {
            override fun onScale(scale: Float): Float {
                if (scale < 0.9f || scale > 1.1f) {
                    val delta = if (scale > 1.0f) 1 else -1
                    val newSp = manager.adjustFontSize(delta)
                    val newPx = spToPx(newSp)
                    terminalViewRef?.setTextSize(newPx)
                    appliedTextSizePx = newPx
                    return 1.0f
                }
                return scale
            }

            override fun onSingleTapUp(e: MotionEvent?) {
                if (!manager.isActiveTabReadOnly()) {
                    showSoftKeyboard()
                }
            }

            override fun shouldBackButtonBeMappedToEscape(): Boolean = false

            override fun shouldEnforceCharBasedInput(): Boolean = true

            override fun shouldUseCtrlSpaceWorkaround(): Boolean = false

            override fun isTerminalViewSelected(): Boolean = !manager.isActiveTabReadOnly()

            override fun copyModeChanged(copyMode: Boolean) = Unit

            override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
                // Swallow typing into the read-only Engine Logs tab
                return manager.isActiveTabReadOnly()
            }

            override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false

            override fun onLongPress(event: MotionEvent?): Boolean {
                // Return false so Termux TerminalView activates native long-press text selection handles
                return false
            }

            override fun readControlKey(): Boolean = manager.readAndConsumeControlKey()

            override fun readAltKey(): Boolean = manager.readAndConsumeAltKey()

            override fun readShiftKey(): Boolean = false

            override fun readFnKey(): Boolean = false

            override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
                return manager.isActiveTabReadOnly()
            }

            override fun onEmulatorSet() {
                manager.onEmulatorReady(terminalViewRef?.currentSession)
            }

            override fun logError(tag: String?, message: String?) = Unit
            override fun logWarn(tag: String?, message: String?) = Unit
            override fun logInfo(tag: String?, message: String?) = Unit
            override fun logDebug(tag: String?, message: String?) = Unit
            override fun logVerbose(tag: String?, message: String?) = Unit
            override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
            override fun logStackTrace(tag: String?, e: Exception?) = Unit
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        // Terminal Tab Strip & Quick Actions (modern white + subtle hairline border)
        Surface(color = PiWebPalette.Bg, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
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
                        snapshot.tabs.forEach { tab ->
                            val selected = tab.id == snapshot.activeTabId
                            FilterChip(
                                selected = selected,
                                onClick = { manager.selectTab(tab.id) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = PiWebPalette.Bg,
                                    labelColor = PiWebPalette.TextMuted,
                                    selectedContainerColor = PiWebPalette.AccentSoft,
                                    selectedLabelColor = PiWebPalette.Accent,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = PiWebPalette.Border,
                                    selectedBorderColor = PiWebPalette.Accent.copy(alpha = 0.4f),
                                ),
                                label = {
                                    Text(
                                        text = if (!tab.isRunning && tab.kind == TerminalTabKind.BASH_SHELL) {
                                            "${tab.title} (已退出)"
                                        } else {
                                            tab.title
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingIcon = if (tab.kind == TerminalTabKind.BASH_SHELL) {
                                    {
                                        IconButton(
                                            onClick = { manager.closeTab(tab.id) },
                                            modifier = Modifier.size(18.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "关闭终端",
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = { manager.createBashSession() },
                        enabled = isRootfsInstalled,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "新建 Bash 会话")
                    }
                    IconButton(
                        onClick = { manager.pasteFromClipboard() },
                        enabled = !isReadOnly,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "粘贴")
                    }
                    IconButton(
                        onClick = { manager.clearActiveScreen() },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "清屏")
                    }
                    IconButton(
                        onClick = { showSoftKeyboard() },
                        enabled = !isReadOnly,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.Keyboard, contentDescription = "弹出软键盘")
                    }
                }
                HorizontalDivider(color = PiWebPalette.Border)
            }
        }

        // TerminalView Surface
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(androidx.compose.ui.graphics.Color.Black),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TerminalView(ctx, null).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(Color.BLACK)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        setTerminalViewClient(viewClient)
                        // CRITICAL: setTextSize initializes mRenderer before attachSession/updateSize
                        val initialPx = spToPx(snapshot.fontSizeSp)
                        setTextSize(initialPx)
                        appliedTextSizePx = initialPx
                        setTypeface(Typeface.MONOSPACE)
                        terminalViewRef = this
                        activeSession?.let { attachSession(it) }
                    }
                },
                update = { view ->
                    terminalViewRef = view
                    val desiredPx = spToPx(snapshot.fontSizeSp)
                    if (view.mRenderer == null || appliedTextSizePx != desiredPx) {
                        view.setTextSize(desiredPx)
                        appliedTextSizePx = desiredPx
                    }
                    val target = activeSession
                    if (target != null && view.currentSession !== target) {
                        view.attachSession(target)
                        view.onScreenUpdated()
                    }
                },
            )
        }

        // Extra Keys Bar (shown for interactive Bash tabs; right inset avoids overlapping bottom-right floating controls)
        if (!isReadOnly) {
            ExtraKeysBar(
                ctrlState = snapshot.ctrlState,
                altState = snapshot.altState,
                enabled = !isReadOnly,
                onToggleCtrl = { lock -> manager.toggleCtrl(lock) },
                onToggleAlt = { lock -> manager.toggleAlt(lock) },
                onSendKeyCode = { code -> sendKeyCodeWithModifiers(code) },
                onSendText = { text -> manager.sendText(text) },
                modifier = Modifier.padding(end = 104.dp),
            )
        }
    }
}
