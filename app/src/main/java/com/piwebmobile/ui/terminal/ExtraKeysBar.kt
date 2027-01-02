// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Two-row mobile terminal extra keys toolbar (`ESC`, `TAB`, `CTRL`, `ALT`, `-`, `/`, `|`,
 * `HOME`, `END`, arrow keys, `PGUP`, `PGDN`) with single-shot/locked modifiers and long-press repeat.
 */
package com.piwebmobile.ui.terminal

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.terminal.ModifierState
import com.piwebmobile.ui.theme.PiWebSharpShape
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Mobile terminal extra keys bar matching the v2.0 blueprint:
 * Row 1: ESC, TAB, CTRL (single-shot / double-tap lock), ALT (single-shot / double-tap lock), -, /, |
 * Row 2: HOME, END, ←, ↓, ↑, → (all repeatable on long press)
 */
@Composable
fun ExtraKeysBar(
    ctrlState: ModifierState,
    altState: ModifierState,
    enabled: Boolean,
    onToggleCtrl: (lock: Boolean) -> Unit,
    onToggleAlt: (lock: Boolean) -> Unit,
    onSendKeyCode: (Int) -> Unit,
    onSendText: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color.Black,
        contentColor = Color.White,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.14f))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RepeatableKeyButton(
                    label = "ESC",
                    enabled = enabled,
                    repeatable = false,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_ESCAPE) },
                )
                RepeatableKeyButton(
                    label = "TAB",
                    enabled = enabled,
                    repeatable = false,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_TAB) },
                )
                ModifierKeyButton(
                    label = "CTRL",
                    state = ctrlState,
                    enabled = enabled,
                    onSingleClick = { onToggleCtrl(false) },
                    onDoubleOrLongClick = { onToggleCtrl(true) },
                )
                ModifierKeyButton(
                    label = "ALT",
                    state = altState,
                    enabled = enabled,
                    onSingleClick = { onToggleAlt(false) },
                    onDoubleOrLongClick = { onToggleAlt(true) },
                )
                RepeatableKeyButton(
                    label = "-",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendText("-") },
                )
                RepeatableKeyButton(
                    label = "/",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendText("/") },
                )
                RepeatableKeyButton(
                    label = "|",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendText("|") },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RepeatableKeyButton(
                    label = "HOME",
                    enabled = enabled,
                    repeatable = false,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_MOVE_HOME) },
                )
                RepeatableKeyButton(
                    label = "END",
                    enabled = enabled,
                    repeatable = false,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_MOVE_END) },
                )
                RepeatableKeyButton(
                    label = "←",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_DPAD_LEFT) },
                )
                RepeatableKeyButton(
                    label = "↓",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_DPAD_DOWN) },
                )
                RepeatableKeyButton(
                    label = "↑",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_DPAD_UP) },
                )
                RepeatableKeyButton(
                    label = "→",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT) },
                )
                RepeatableKeyButton(
                    label = "PGUP",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_PAGE_UP) },
                )
                RepeatableKeyButton(
                    label = "PGDN",
                    enabled = enabled,
                    repeatable = true,
                    onTrigger = { onSendKeyCode(KeyEvent.KEYCODE_PAGE_DOWN) },
                )
            }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModifierKeyButton(
    label: String,
    state: ModifierState,
    enabled: Boolean,
    onSingleClick: () -> Unit,
    onDoubleOrLongClick: () -> Unit,
) {
    val containerColor = when (state) {
        ModifierState.OFF -> Color(0xFF141414)
        ModifierState.ARMED -> Color(0xFF2A2A2A)
        ModifierState.LOCKED -> Color.White
    }
    val contentColor = when (state) {
        ModifierState.OFF -> Color.White
        ModifierState.ARMED -> Color.White
        ModifierState.LOCKED -> Color.Black
    }
    val borderStroke = when (state) {
        ModifierState.OFF -> null
        ModifierState.ARMED -> BorderStroke(1.dp, Color.White)
        ModifierState.LOCKED -> null
    }
    val displayText = when (state) {
        ModifierState.OFF -> label
        ModifierState.ARMED -> "$label·"
        ModifierState.LOCKED -> "$label*"
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        border = borderStroke,
        shape = PiWebSharpShape,
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 52.dp)
            .combinedClickable(
                enabled = enabled,
                onClick = onSingleClick,
                onDoubleClick = onDoubleOrLongClick,
                onLongClick = onDoubleOrLongClick,
            ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Text(
                text = displayText,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (state != ModifierState.OFF) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun RepeatableKeyButton(
    label: String,
    enabled: Boolean,
    repeatable: Boolean,
    onTrigger: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    Surface(
        color = Color(0xFF141414),
        contentColor = if (enabled) {
            Color.White
        } else {
            Color.White.copy(alpha = 0.35f)
        },
        border = null,
        shape = PiWebSharpShape,
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 44.dp)
            .pointerInput(enabled, repeatable) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        onTrigger()
                        var repeatJob: Job? = null
                        if (repeatable) {
                            repeatJob = scope.launch {
                                delay(380L)
                                while (isActive) {
                                    onTrigger()
                                    delay(75L)
                                }
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            repeatJob?.cancel()
                        }
                    },
                )
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
