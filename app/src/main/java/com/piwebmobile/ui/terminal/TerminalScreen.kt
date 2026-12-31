/**
 * Native PTY terminal screen embedding Termux [TerminalView] + [ExtraKeysBar].
 *
 * Uses the original Material 3 baseline color scheme so terminal tabs and extra-key buttons
 * preserve their original appearance, creates an isolated [TerminalView] per tab (`key(activeTabId)`)
 * with `post { requestFocus(); restartInput(); showSoftInput() }` for reliable Android IME input,
 * and defaults to `InputType.TYPE_NULL` (Termux standard, except Samsung IME) so OEM keyboards
 * never swallow composing characters.
 */
package com.piwebmobile.ui.terminal

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.provider.Settings
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.piwebmobile.app.AppContainer
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.terminal.TerminalTabKind
import com.piwebmobile.ui.theme.PiWebSharpShape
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
    val s = LocalAppStrings.current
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
            terminalViewRef?.setTerminalCursorBlinkerState(false, false)
            manager.setScreenUpdateCallback(null)
            terminalViewRef = null
        }
    }

    val isReadOnly = snapshot.activeTab?.kind == TerminalTabKind.ENGINE_LOGS

    val enforceCharBasedInput = remember(context) {
        val imeId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty().lowercase()
        imeId.contains("samsung") || imeId.contains("honeyboard")
    }

    fun spToPx(sp: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        sp.toFloat(),
        context.resources.displayMetrics,
    ).roundToInt().coerceAtLeast(16)

    fun showSoftKeyboard(view: TerminalView? = terminalViewRef) {
        val targetView = view ?: return
        if (manager.isActiveTabReadOnly()) return
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        targetView.post {
            if (!targetView.hasFocus()) {
                targetView.requestFocusFromTouch()
                targetView.requestFocus()
            }
            imm.restartInput(targetView)
            imm.showSoftInput(targetView, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun toggleSoftKeyboard(view: TerminalView? = terminalViewRef) {
        val targetView = view ?: return
        if (manager.isActiveTabReadOnly()) return
        val imeVisible = ViewCompat.getRootWindowInsets(targetView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (imeVisible) {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(targetView.windowToken, 0)
        } else {
            showSoftKeyboard(targetView)
        }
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

    // Monochrome black-and-white theme (black background, white text/icons) matching terminal canvas
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = ComposeColor.White,
            onPrimary = ComposeColor.Black,
            background = ComposeColor.Black,
            onBackground = ComposeColor.White,
            surface = ComposeColor.Black,
            onSurface = ComposeColor.White,
            surfaceVariant = ComposeColor.Black,
            onSurfaceVariant = ComposeColor.White,
            outline = ComposeColor.White,
        ),
    ) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(ComposeColor.Black)
                .imePadding(),
        ) {
            // Terminal Tab Strip & Quick Actions (black background, white text)
            Surface(
                color = ComposeColor.Black,
                contentColor = ComposeColor.White,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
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
                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            snapshot.tabs.forEach { tab ->
                                val selected = tab.id == snapshot.activeTabId
                                FilterChip(
                                    selected = selected,
                                    onClick = { manager.selectTab(tab.id) },
                                    shape = PiWebSharpShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = ComposeColor.Black,
                                        labelColor = ComposeColor.White,
                                        selectedContainerColor = ComposeColor.White,
                                        selectedLabelColor = ComposeColor.Black,
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = ComposeColor.White.copy(alpha = 0.4f),
                                        selectedBorderColor = ComposeColor.White,
                                    ),
                                    label = {
                                        Text(
                                            text = if (!tab.isRunning && tab.kind == TerminalTabKind.BASH_SHELL) {
                                                fmt(s.terminalTabExitedFmt, "title" to tab.title)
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
                                                    contentDescription = s.cdCloseTerminal,
                                                    tint = if (selected) ComposeColor.Black else ComposeColor.White,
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
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = s.cdNewBashSession,
                                tint = if (isRootfsInstalled) ComposeColor.White else ComposeColor.White.copy(alpha = 0.35f),
                            )
                        }
                        if (isReadOnly) {
                            IconButton(
                                onClick = {
                                    val copied = manager.copyEngineLogsToClipboard()
                                    if (copied) {
                                        Toast.makeText(
                                            context,
                                            AppI18n.strings().copiedToClipboard,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            AppI18n.strings().wizardNoLogs,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = s.wizardCopyLogs,
                                    tint = ComposeColor.White,
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { manager.pasteFromClipboard() },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = s.cdPaste,
                                    tint = ComposeColor.White,
                                )
                            }
                        }
                        IconButton(
                            onClick = { manager.clearActiveScreen() },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = s.cdClearScreen,
                                tint = ComposeColor.White,
                            )
                        }
                        IconButton(
                            onClick = { toggleSoftKeyboard() },
                            enabled = !isReadOnly,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Keyboard,
                                contentDescription = s.cdToggleKeyboard,
                                tint = if (!isReadOnly) ComposeColor.White else ComposeColor.White.copy(alpha = 0.35f),
                            )
                        }
                    }
                    HorizontalDivider(color = ComposeColor.White.copy(alpha = 0.25f))
                }
            }

            // TerminalView Surface (isolated per tab id so IME InputConnection & focus never go stale)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Color.Black),
            ) {
                key(snapshot.activeTabId) {
                    val tabReadOnly = isReadOnly
                    val sessionForTab = activeSession
                    val viewClient = remember(snapshot.activeTabId, manager, enforceCharBasedInput) {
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
                                if (tabReadOnly) {
                                    Toast.makeText(
                                        context,
                                        AppI18n.strings().engineLogsReadOnlyToast,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    showSoftKeyboard(terminalViewRef)
                                }
                            }

                            override fun shouldBackButtonBeMappedToEscape(): Boolean = false

                            override fun shouldEnforceCharBasedInput(): Boolean = enforceCharBasedInput

                            override fun shouldUseCtrlSpaceWorkaround(): Boolean = false

                            override fun isTerminalViewSelected(): Boolean = !tabReadOnly

                            override fun copyModeChanged(copyMode: Boolean) = Unit

                            override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
                                return tabReadOnly
                            }

                            override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false

                            override fun onLongPress(event: MotionEvent?): Boolean = false

                            override fun readControlKey(): Boolean = manager.readAndConsumeControlKey()

                            override fun readAltKey(): Boolean = manager.readAndConsumeAltKey()

                            override fun readShiftKey(): Boolean = false

                            override fun readFnKey(): Boolean = false

                            override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
                                return tabReadOnly
                            }

                            override fun onEmulatorSet() {
                                val view = terminalViewRef
                                manager.onEmulatorReady(view?.currentSession)
                                // Note: Termux TerminalView calls onEmulatorSet() on EVERY onSizeChanged()
                                // resize (including when the soft keyboard closes and imePadding shrinks),
                                // so never call showSoftKeyboard() here or closing the keyboard re-opens it.
                                if (!tabReadOnly && view != null) {
                                    view.setTerminalCursorBlinkerState(true, true)
                                }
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

                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            TerminalView(ctx, null).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                setBackgroundColor(Color.BLACK)
                                // Keep focusable even on read-only Engine Logs so Termux
                                // startTextSelectionMode() can call requestFocus() for long-press copy.
                                isFocusable = true
                                isFocusableInTouchMode = true
                                setTerminalViewClient(viewClient)
                                // CRITICAL: setTextSize initializes mRenderer before attachSession/updateSize
                                val initialPx = spToPx(snapshot.fontSizeSp)
                                setTextSize(initialPx)
                                appliedTextSizePx = initialPx
                                setTypeface(Typeface.MONOSPACE)
                                setTerminalCursorBlinkerRate(500)
                                terminalViewRef = this
                                sessionForTab?.let { attachSession(it) }
                                if (!tabReadOnly) {
                                    showSoftKeyboard(this)
                                }
                            }
                        },
                        update = { view ->
                            terminalViewRef = view
                            view.isFocusable = true
                            view.isFocusableInTouchMode = true
                            val desiredPx = spToPx(snapshot.fontSizeSp)
                            if (view.mRenderer == null || appliedTextSizePx != desiredPx) {
                                view.setTextSize(desiredPx)
                                appliedTextSizePx = desiredPx
                            }
                            if (sessionForTab != null && view.currentSession !== sessionForTab) {
                                view.attachSession(sessionForTab)
                                view.onScreenUpdated()
                                if (!tabReadOnly) {
                                    showSoftKeyboard(view)
                                }
                            }
                        },
                    )
                }
            }

            // Extra Keys Bar (full-width, zero right gap; floating buttons move up cleanly above it)
            if (!isReadOnly) {
                ExtraKeysBar(
                    ctrlState = snapshot.ctrlState,
                    altState = snapshot.altState,
                    enabled = !isReadOnly,
                    onToggleCtrl = { lock -> manager.toggleCtrl(lock) },
                    onToggleAlt = { lock -> manager.toggleAlt(lock) },
                    onSendKeyCode = { code -> sendKeyCodeWithModifiers(code) },
                    onSendText = { text -> manager.sendText(text) },
                )
            }
        }
    }
}
