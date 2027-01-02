// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Crash-isolated floating bottom-right control overlay replacing the top tab strip and
 * bottom/rail navigation bars.
 *
 * Layout & Interaction:
 * - Flat, zero-shadow modern-white unified dual-button bar (always treated as a single indivisible unit):
 *   - Left button: compact tab switcher button expanding a pure tab list menu where each tab
 *     shows a single line (custom name <= 10 chars, or live first 10 chars of user's latest sentence)
 *     plus rename and close controls.
 *   - Right button: compact main FAB expanding a slender vertical column of all app actions
 *     (Web / Terminal / Split[wide] / Settings / New Tab / Reload / Restart Engine / Hide 15s).
 * - Long-pressing the unified dual-button unit for 8 seconds (zero visual hint beforehand; at 8s
 *   the whole unit lights up with an accent border and vibrates once) unlocks vertical-only
 *   dragging (no rotation) within `[0, 1/3]` of distributable screen height.
 * - Persistence stores ONLY the normalized portrait ratio `p in [0, 1/3]` (`offset / netHeight`),
 *   so rotating between portrait and landscape scales the offset proportionally and keeps the
 *   above-button : below-button height ratio strictly constant.
 * - Soft keyboard (IME) is treated as the new bottom floor so the current orientation's distance
 *   is preserved above the keyboard.
 */
package com.piwebmobile.ui.workspace

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.piwebmobile.browser.MAX_TAB_LABEL_CHARS
import com.piwebmobile.browser.WebTabUiState
import com.piwebmobile.browser.trimTabLabel
import com.piwebmobile.data.MAX_FLOATING_CONTROLS_RATIO
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebTextFieldColors
import kotlinx.coroutines.delay

private const val HIDE_CONTROLS_DURATION_MS = 15_000L
private const val DRAG_HOLD_TIMEOUT_MS = 8_000L
private const val TRIGGER_HEIGHT_DP = 38f
private const val BASE_BOTTOM_MARGIN_DP = 10f

enum class FloatingPanel {
    NONE,
    ACTIONS,
    TABS,
}

@Composable
fun FloatingWorkspaceControlsOverlay(
    expandedPanel: FloatingPanel,
    onChangePanel: (FloatingPanel) -> Unit,
    currentSection: WorkspaceSection,
    supportsSplitScreen: Boolean,
    extraBottomPadding: Dp = 0.dp,
    savedPortraitRatio: Float,
    onPersistPortraitRatio: (Float) -> Unit,
    tabs: List<WebTabUiState>,
    activeTabId: String?,
    onSelectSection: (WorkspaceSection) -> Unit,
    onSelectTab: (String) -> Unit,
    onRenameTab: (String, String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onReload: () -> Unit,
    onRestartEngine: () -> Unit,
) {
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val viewConfiguration = LocalViewConfiguration.current

    var renamingTab by remember { mutableStateOf<WebTabUiState?>(null) }
    var hideTrigger by remember { mutableIntStateOf(0) }
    var controlsHidden by remember { mutableStateOf(false) }

    // Always stores normalized portrait ratio p in [0, 1/3] so orientation changes preserve
    // `spaceAbove / spaceBelow = (1 - p) / p`.
    var liveRatio by remember {
        mutableFloatStateOf(savedPortraitRatio.coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO))
    }
    var isDragging by remember { mutableStateOf(false) }
    var unifiedBarCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    LaunchedEffect(savedPortraitRatio) {
        if (!isDragging) {
            liveRatio = savedPortraitRatio.coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO)
        }
    }

    LaunchedEffect(hideTrigger) {
        if (hideTrigger > 0) {
            controlsHidden = true
            delay(HIDE_CONTROLS_DURATION_MS)
            controlsHidden = false
        }
    }

    AnimatedVisibility(
        visible = !controlsHidden,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Click-outside scrim covers entire screen cleanly
            if (expandedPanel != FloatingPanel.NONE) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.06f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onChangePanel(FloatingPanel.NONE) },
                        ),
                )
            }

            // Measure full-screen height above navigation bar (status bar hidden) so orientation scaling
            // uses the full distributable height `S`, while `.imePadding()` shifts the floor to keyboard top.
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                val distributableHeightDp = (maxHeight.value - TRIGGER_HEIGHT_DP - BASE_BOTTOM_MARGIN_DP)
                    .coerceAtLeast(1f)
                val clampedRatio = liveRatio.coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO)
                val scaledUserOffsetDp = clampedRatio * distributableHeightDp

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                ) {
                    val availableAboveImeDp = (maxHeight.value - TRIGGER_HEIGHT_DP - BASE_BOTTOM_MARGIN_DP)
                        .coerceAtLeast(0f)
                    val desiredExtraOffsetDp = maxOf(scaledUserOffsetDp, extraBottomPadding.value)
                    val boundedExtraOffsetDp = desiredExtraOffsetDp.coerceAtMost(availableAboveImeDp)

                    val animatedBottomPadding by animateDpAsState(
                        targetValue = BASE_BOTTOM_MARGIN_DP.dp + boundedExtraOffsetDp.dp,
                        label = "floatingControlsBottomOffset",
                    )
                    val dragBottomPadding = BASE_BOTTOM_MARGIN_DP.dp +
                        scaledUserOffsetDp.coerceAtMost(availableAboveImeDp).dp
                    val appliedBottomPadding = if (isDragging) dragBottomPadding else animatedBottomPadding

                    val menuMaxHeight = (maxHeight - appliedBottomPadding - TRIGGER_HEIGHT_DP.dp - 12.dp)
                        .coerceAtLeast(120.dp)

                    val latestRatio by rememberUpdatedState(clampedRatio)
                    val latestDistributableHeightDp by rememberUpdatedState(distributableHeightDp)
                    val latestOnChangePanel by rememberUpdatedState(onChangePanel)
                    val latestOnPersistPortraitRatio by rememberUpdatedState(onPersistPortraitRatio)

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 10.dp, bottom = appliedBottomPadding),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 1. Main Actions Panel ("小小一列")
                        AnimatedVisibility(
                            visible = expandedPanel == FloatingPanel.ACTIONS,
                            enter = fadeIn() + scaleIn(
                                initialScale = 0.92f,
                                transformOrigin = TransformOrigin(1f, 1f),
                            ),
                            exit = fadeOut() + scaleOut(
                                targetScale = 0.92f,
                                transformOrigin = TransformOrigin(1f, 1f),
                            ),
                        ) {
                            ActionsVerticalColumn(
                                currentSection = currentSection,
                                supportsSplitScreen = supportsSplitScreen,
                                maxMenuHeight = menuMaxHeight,
                                onSelectSection = { section ->
                                    onSelectSection(section)
                                    onChangePanel(FloatingPanel.NONE)
                                },
                                onNewTab = {
                                    onNewTab()
                                    onChangePanel(FloatingPanel.NONE)
                                },
                                onReload = {
                                    onReload()
                                    onChangePanel(FloatingPanel.NONE)
                                },
                                onRestartEngine = {
                                    onRestartEngine()
                                    onChangePanel(FloatingPanel.NONE)
                                },
                                onHideControls = {
                                    onChangePanel(FloatingPanel.NONE)
                                    hideTrigger++
                                },
                            )
                        }

                        // 2. Pure Session Tabs Panel (only tabs: single-line user last sentence or custom name)
                        AnimatedVisibility(
                            visible = expandedPanel == FloatingPanel.TABS,
                            enter = fadeIn() + scaleIn(
                                initialScale = 0.94f,
                                transformOrigin = TransformOrigin(0.85f, 1f),
                            ),
                            exit = fadeOut() + scaleOut(
                                targetScale = 0.94f,
                                transformOrigin = TransformOrigin(0.85f, 1f),
                            ),
                        ) {
                            SessionTabsMenu(
                                tabs = tabs,
                                activeTabId = activeTabId,
                                maxMenuHeight = menuMaxHeight,
                                onSelectTab = { tabId ->
                                    onSelectTab(tabId)
                                    onChangePanel(FloatingPanel.NONE)
                                },
                                onRequestRename = { tab ->
                                    renamingTab = tab
                                },
                                onCloseTab = { tabId ->
                                    onCloseTab(tabId)
                                },
                            )
                        }

                        // 3. Unified indivisible flat dual-button unit: [Tabs] + [Actions]
                        //    - Zero shadow; never split on drag, highlight, or layout.
                        //    - No visual cue before 8s; at 8s lights up outer border + vibrates once,
                        //      then unlocks vertical-only drag within `[0, 1/3]` distributable ratio.
                        Surface(
                            shape = PiWebSharpShape,
                            color = Color.Transparent,
                            border = if (isDragging) {
                                BorderStroke(2.dp, PiWebPalette.Accent)
                            } else {
                                null
                            },
                            shadowElevation = 0.dp,
                            modifier = Modifier
                                .onGloballyPositioned { unifiedBarCoords = it }
                                .pointerInput(density, viewConfiguration) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass = PointerEventPass.Initial,
                                        )
                                        val touchSlop = viewConfiguration.touchSlop
                                        val startLocalPos = down.position
                                        var holdSucceeded = false

                                        val prematureResult = withTimeoutOrNull(DRAG_HOLD_TIMEOUT_MS) {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val tracked = event.changes.firstOrNull { it.id == down.id }
                                                    ?: event.changes.firstOrNull()
                                                if (tracked == null || !tracked.pressed) {
                                                    return@withTimeoutOrNull true
                                                }
                                                if ((tracked.position - startLocalPos).getDistance() > touchSlop) {
                                                    return@withTimeoutOrNull true
                                                }
                                            }
                                        }
                                        if (prematureResult == null) {
                                            holdSucceeded = true
                                        }
                                        if (!holdSucceeded) {
                                            return@awaitEachGesture
                                        }

                                        // 8s reached without release or drag slop: activate unified drag mode
                                        isDragging = true
                                        latestOnChangePanel(FloatingPanel.NONE)
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)

                                        val distributablePx = with(density) {
                                            latestDistributableHeightDp.dp.toPx()
                                        }.coerceAtLeast(1f)
                                        val maxOffsetPx = distributablePx * MAX_FLOATING_CONTROLS_RATIO
                                        var currentOffsetPx = (latestRatio * distributablePx)
                                            .coerceIn(0f, maxOffsetPx)

                                        var lastRootY = unifiedBarCoords
                                            ?.takeIf { it.isAttached }
                                            ?.localToRoot(startLocalPos)
                                            ?.y
                                            ?: startLocalPos.y

                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                event.changes.forEach { it.consume() }
                                                val tracked = event.changes.firstOrNull { it.id == down.id }
                                                    ?: event.changes.firstOrNull()
                                                if (tracked == null || !tracked.pressed) {
                                                    break
                                                }
                                                val currentRootY = unifiedBarCoords
                                                    ?.takeIf { it.isAttached }
                                                    ?.localToRoot(tracked.position)
                                                    ?.y
                                                    ?: tracked.position.y
                                                val deltaY = currentRootY - lastRootY
                                                lastRootY = currentRootY

                                                // Moving finger UP (deltaY < 0) increases offset ratio
                                                currentOffsetPx = (currentOffsetPx - deltaY)
                                                    .coerceIn(0f, maxOffsetPx)
                                                liveRatio = (currentOffsetPx / distributablePx)
                                                    .coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO)
                                            }
                                        } finally {
                                            val finalRatio = (currentOffsetPx / distributablePx)
                                                .coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO)
                                            liveRatio = finalRatio
                                            isDragging = false
                                            latestOnPersistPortraitRatio(finalRatio)
                                        }
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(if (isDragging) 2.dp else 0.dp),
                                horizontalArrangement = Arrangement.spacedBy(0.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val strings = LocalAppStrings.current
                                val tabsOpen = expandedPanel == FloatingPanel.TABS
                                FloatingPillTrigger(
                                    active = tabsOpen,
                                    onClick = {
                                        onChangePanel(if (tabsOpen) FloatingPanel.NONE else FloatingPanel.TABS)
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Layers,
                                        contentDescription = strings.cdSwitchTabs,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (tabsOpen) PiWebPalette.Accent else PiWebPalette.Text,
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = tabs.size.coerceAtLeast(1).toString(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (tabsOpen) PiWebPalette.Accent else PiWebPalette.Text,
                                        maxLines = 1,
                                    )
                                }

                                val actionsOpen = expandedPanel == FloatingPanel.ACTIONS
                                FloatingSquareTrigger(
                                    active = actionsOpen,
                                    onClick = {
                                        onChangePanel(if (actionsOpen) FloatingPanel.NONE else FloatingPanel.ACTIONS)
                                    },
                                ) {
                                    Icon(
                                        imageVector = if (actionsOpen) Icons.Default.Close else Icons.Default.GridView,
                                        contentDescription = strings.cdActionsMenu,
                                        modifier = Modifier.size(18.dp),
                                        tint = if (actionsOpen) PiWebPalette.Accent else PiWebPalette.Text,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val editing = renamingTab
    if (editing != null) {
        RenameTabDialog(
            tab = editing,
            onDismiss = { renamingTab = null },
            onConfirm = { newName ->
                onRenameTab(editing.id, newName)
                renamingTab = null
            },
        )
    }
}

@Composable
private fun FloatingPillTrigger(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = PiWebSharpShape,
        color = if (active) PiWebPalette.AccentSoft else PiWebPalette.BgPanel.copy(alpha = 0.94f),
        border = if (active) {
            BorderStroke(0.5.dp, PiWebPalette.Accent.copy(alpha = 0.55f))
        } else {
            BorderStroke(0.5.dp, PiWebPalette.BorderSubtle)
        },
        shadowElevation = 0.dp,
        modifier = Modifier.height(38.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun FloatingSquareTrigger(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = PiWebSharpShape,
        color = if (active) PiWebPalette.AccentSoft else PiWebPalette.BgPanel.copy(alpha = 0.94f),
        border = if (active) {
            BorderStroke(0.5.dp, PiWebPalette.Accent.copy(alpha = 0.55f))
        } else {
            BorderStroke(0.5.dp, PiWebPalette.BorderSubtle)
        },
        shadowElevation = 0.dp,
        modifier = Modifier.size(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun ActionsVerticalColumn(
    currentSection: WorkspaceSection,
    supportsSplitScreen: Boolean,
    maxMenuHeight: Dp,
    onSelectSection: (WorkspaceSection) -> Unit,
    onNewTab: () -> Unit,
    onReload: () -> Unit,
    onRestartEngine: () -> Unit,
    onHideControls: () -> Unit,
) {
    val s = LocalAppStrings.current
    Surface(
        shape = PiWebSharpShape,
        color = PiWebPalette.Bg,
        border = BorderStroke(0.5.dp, PiWebPalette.BorderSubtle),
        shadowElevation = 0.dp,
        modifier = Modifier
            .width(172.dp)
            .heightIn(max = maxMenuHeight),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            MenuDragHintHeader()
            CompactActionRow(
                icon = Icons.Default.Language,
                label = "Pi-Web",
                selected = currentSection == WorkspaceSection.WEB,
                onClick = { onSelectSection(WorkspaceSection.WEB) },
            )
            if (supportsSplitScreen) {
                CompactActionRow(
                    icon = Icons.Default.ViewSidebar,
                    label = s.actionSplit,
                    selected = currentSection == WorkspaceSection.SPLIT,
                    onClick = { onSelectSection(WorkspaceSection.SPLIT) },
                )
            }
            CompactActionRow(
                icon = Icons.Default.Terminal,
                label = s.actionTerminal,
                selected = currentSection == WorkspaceSection.TERMINAL,
                onClick = { onSelectSection(WorkspaceSection.TERMINAL) },
            )
            CompactActionRow(
                icon = Icons.Default.Code,
                label = s.actionUserScript,
                selected = currentSection == WorkspaceSection.USER_SCRIPT,
                onClick = { onSelectSection(WorkspaceSection.USER_SCRIPT) },
            )
            CompactActionRow(
                icon = Icons.Default.Settings,
                label = s.actionSettings,
                selected = currentSection == WorkspaceSection.SETTINGS,
                onClick = { onSelectSection(WorkspaceSection.SETTINGS) },
            )

            HorizontalDivider(
                thickness = 0.5.dp,
                color = PiWebPalette.BorderSubtle,
            )

            CompactActionRow(
                icon = Icons.Default.Add,
                label = s.actionNewTab,
                selected = false,
                onClick = onNewTab,
            )
            CompactActionRow(
                icon = Icons.Default.Refresh,
                label = s.actionReload,
                selected = false,
                onClick = onReload,
            )
            CompactActionRow(
                icon = Icons.Default.RestartAlt,
                label = s.actionRestartEngine,
                selected = false,
                onClick = onRestartEngine,
            )
            CompactActionRow(
                icon = Icons.Default.VisibilityOff,
                label = s.actionHideControls15s,
                selected = false,
                onClick = onHideControls,
            )
        }
    }
}

@Composable
private fun CompactActionRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) PiWebPalette.AccentSoft else Color.Transparent
    val fgColor = if (selected) PiWebPalette.Accent else PiWebPalette.Text

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(16.dp),
            tint = fgColor,
        )
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SessionTabsMenu(
    tabs: List<WebTabUiState>,
    activeTabId: String?,
    maxMenuHeight: Dp,
    onSelectTab: (String) -> Unit,
    onRequestRename: (WebTabUiState) -> Unit,
    onCloseTab: (String) -> Unit,
) {
    val s = LocalAppStrings.current
    Surface(
        shape = PiWebSharpShape,
        color = PiWebPalette.Bg,
        border = BorderStroke(0.5.dp, PiWebPalette.BorderSubtle),
        shadowElevation = 0.dp,
        modifier = Modifier
            .width(248.dp)
            .heightIn(max = maxMenuHeight),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            MenuDragHintHeader()
            if (tabs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = s.newSession,
                        fontSize = 13.sp,
                        color = PiWebPalette.TextMuted,
                        maxLines = 1,
                    )
                }
            } else {
                tabs.forEach { tab ->
                    val selected = tab.id == activeTabId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) PiWebPalette.AccentSoft else Color.Transparent)
                            .clickable { onSelectTab(tab.id) }
                            .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    if (selected) PiWebPalette.Accent else PiWebPalette.BorderStrong,
                                    PiWebSharpShape,
                                ),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tab.displayLabel,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) PiWebPalette.Accent else PiWebPalette.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onRequestRename(tab) },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = s.cdRenameTab,
                                modifier = Modifier.size(15.dp),
                                tint = PiWebPalette.TextMuted,
                            )
                        }
                        IconButton(
                            onClick = { onCloseTab(tab.id) },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = s.cdCloseTab,
                                modifier = Modifier.size(15.dp),
                                tint = PiWebPalette.TextMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuDragHintHeader() {
    val s = LocalAppStrings.current
    Text(
        text = s.dragHintText,
        fontSize = 9.sp,
        lineHeight = 11.sp,
        color = PiWebPalette.TextDim,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .background(PiWebPalette.BgPanel)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun RenameTabDialog(
    tab: WebTabUiState,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val s = LocalAppStrings.current
    var input by remember(tab.id) {
        mutableStateOf(tab.customName.orEmpty())
    }
    val currentLength = remember(input) {
        input.codePointCount(0, input.length)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = PiWebSharpShape,
        containerColor = PiWebPalette.Bg,
        title = {
            Text(
                text = s.renameTabTitle,
                style = MaterialTheme.typography.titleMedium,
                color = PiWebPalette.Text,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { next ->
                        // Allow clearing freely; cap non-empty input at 10 Unicode code points
                        input = if (next.codePointCount(0, next.length) <= MAX_TAB_LABEL_CHARS) {
                            next
                        } else {
                            trimTabLabel(next, MAX_TAB_LABEL_CHARS)
                        }
                    },
                    singleLine = true,
                    shape = PiWebSharpShape,
                    colors = piWebTextFieldColors(),
                    placeholder = {
                        Text(
                            text = s.renameTabPlaceholder,
                            fontSize = 13.sp,
                            color = PiWebPalette.TextDim,
                        )
                    },
                    supportingText = {
                        val fallbackHint = tab.lastUserSentence.ifBlank { s.newSession }
                        Text(
                            text = fmt(
                                s.renameTabSupportingFmt,
                                "current" to currentLength,
                                "max" to MAX_TAB_LABEL_CHARS,
                                "fallback" to fallbackHint,
                            ),
                            color = PiWebPalette.TextMuted,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(shape = PiWebSharpShape, onClick = { onConfirm(input) }) {
                Text(s.save)
            }
        },
        dismissButton = {
            Row {
                if (input.isNotEmpty()) {
                    TextButton(shape = PiWebSharpShape, onClick = { input = "" }) {
                        Text(s.clear, color = PiWebPalette.TextMuted)
                    }
                }
                TextButton(shape = PiWebSharpShape, onClick = onDismiss) {
                    Text(s.cancel, color = PiWebPalette.TextMuted)
                }
            }
        },
    )
}
