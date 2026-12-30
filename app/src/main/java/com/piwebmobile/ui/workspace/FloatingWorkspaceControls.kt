/**
 * Crash-isolated floating bottom-right control overlay replacing the top tab strip and
 * bottom/rail navigation bars.
 *
 * Layout:
 * - Bottom-right anchor pair:
 *   - Right button: compact main FAB expanding a slender vertical column of all app actions
 *     (Web / Terminal / Split[wide] / Settings / New Tab / Reload / Restart Engine / Hide 15s).
 *   - Left button: compact tab switcher button expanding a pure tab list menu where each tab
 *     shows a single line (custom name <= 10 chars, or live first 10 chars of user's latest sentence)
 *     plus rename and close controls.
 * - Tapping the toggle button again or tapping anywhere on the outside scrim collapses the panel.
 * - Runs strictly in the Android Compose host layer, completely isolated from GeckoSession crashes.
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.piwebmobile.browser.MAX_TAB_LABEL_CHARS
import com.piwebmobile.browser.WebTabUiState
import com.piwebmobile.browser.trimTabLabel
import com.piwebmobile.ui.theme.PiWebPalette
import kotlinx.coroutines.delay

private const val HIDE_CONTROLS_DURATION_MS = 15_000L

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
    var renamingTab by remember { mutableStateOf<WebTabUiState?>(null) }
    var hideTrigger by remember { mutableIntStateOf(0) }
    var controlsHidden by remember { mutableStateOf(false) }

    LaunchedEffect(hideTrigger) {
        if (hideTrigger > 0) {
            controlsHidden = true
            delay(HIDE_CONTROLS_DURATION_MS)
            controlsHidden = false
        }
    }

    val animatedBottomPadding by animateDpAsState(
        targetValue = 10.dp + extraBottomPadding,
        label = "floatingControlsBottomOffset",
    )

    AnimatedVisibility(
        visible = !controlsHidden,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Click-outside scrim to collapse whichever floating panel is expanded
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

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(end = 10.dp, bottom = animatedBottomPadding),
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

                // 3. Bottom-right fixed compact dual triggers: [Tabs] (left) + [Actions] (right)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tabsOpen = expandedPanel == FloatingPanel.TABS
                    FloatingPillTrigger(
                        active = tabsOpen,
                        onClick = {
                            onChangePanel(if (tabsOpen) FloatingPanel.NONE else FloatingPanel.TABS)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Layers,
                            contentDescription = "切换标签页",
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
                            contentDescription = "功能菜单",
                            modifier = Modifier.size(18.dp),
                            tint = if (actionsOpen) PiWebPalette.Accent else PiWebPalette.Text,
                        )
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
        shape = RoundedCornerShape(19.dp),
        color = if (active) PiWebPalette.AccentSoft else PiWebPalette.Bg.copy(alpha = 0.96f),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) PiWebPalette.Accent.copy(alpha = 0.45f) else PiWebPalette.BorderStrong,
        ),
        shadowElevation = 4.dp,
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
        shape = CircleShape,
        color = if (active) PiWebPalette.AccentSoft else PiWebPalette.Bg.copy(alpha = 0.96f),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) PiWebPalette.Accent.copy(alpha = 0.45f) else PiWebPalette.BorderStrong,
        ),
        shadowElevation = 4.dp,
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
    onSelectSection: (WorkspaceSection) -> Unit,
    onNewTab: () -> Unit,
    onReload: () -> Unit,
    onRestartEngine: () -> Unit,
    onHideControls: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = PiWebPalette.Bg,
        border = BorderStroke(1.dp, PiWebPalette.Border),
        shadowElevation = 6.dp,
        modifier = Modifier.width(156.dp),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 5.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CompactActionRow(
                icon = Icons.Default.Language,
                label = "Pi-Web",
                selected = currentSection == WorkspaceSection.WEB,
                onClick = { onSelectSection(WorkspaceSection.WEB) },
            )
            if (supportsSplitScreen) {
                CompactActionRow(
                    icon = Icons.Default.ViewSidebar,
                    label = "分屏",
                    selected = currentSection == WorkspaceSection.SPLIT,
                    onClick = { onSelectSection(WorkspaceSection.SPLIT) },
                )
            }
            CompactActionRow(
                icon = Icons.Default.Terminal,
                label = "终端",
                selected = currentSection == WorkspaceSection.TERMINAL,
                onClick = { onSelectSection(WorkspaceSection.TERMINAL) },
            )
            CompactActionRow(
                icon = Icons.Default.Settings,
                label = "文件/设置",
                selected = currentSection == WorkspaceSection.SETTINGS,
                onClick = { onSelectSection(WorkspaceSection.SETTINGS) },
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                color = PiWebPalette.Border,
            )

            CompactActionRow(
                icon = Icons.Default.Add,
                label = "新建标签",
                selected = false,
                onClick = onNewTab,
            )
            CompactActionRow(
                icon = Icons.Default.Refresh,
                label = "刷新页面",
                selected = false,
                onClick = onReload,
            )
            CompactActionRow(
                icon = Icons.Default.RestartAlt,
                label = "重启引擎",
                selected = false,
                onClick = onRestartEngine,
            )
            CompactActionRow(
                icon = Icons.Default.VisibilityOff,
                label = "隐藏双按钮15s",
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
            .clip(RoundedCornerShape(9.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
    onSelectTab: (String) -> Unit,
    onRequestRename: (WebTabUiState) -> Unit,
    onCloseTab: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = PiWebPalette.Bg,
        border = BorderStroke(1.dp, PiWebPalette.Border),
        shadowElevation = 6.dp,
        modifier = Modifier
            .width(248.dp)
            .heightIn(max = 360.dp),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = 5.dp, horizontal = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (tabs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "新会话",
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
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) PiWebPalette.AccentSoft else Color.Transparent)
                            .clickable { onSelectTab(tab.id) }
                            .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) PiWebPalette.Accent else PiWebPalette.BorderStrong,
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
                                contentDescription = "重命名标签",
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
                                contentDescription = "关闭标签",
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
private fun RenameTabDialog(
    tab: WebTabUiState,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember(tab.id) {
        mutableStateOf(tab.customName.orEmpty())
    }
    val currentLength = remember(input) {
        input.codePointCount(0, input.length)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PiWebPalette.Bg,
        title = {
            Text(
                text = "重命名标签",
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
                    placeholder = {
                        Text(
                            text = "留空保存恢复显示最后一句",
                            fontSize = 13.sp,
                            color = PiWebPalette.TextDim,
                        )
                    },
                    supportingText = {
                        val fallbackHint = tab.lastUserSentence.ifBlank { "新会话" }
                        Text(
                            text = "$currentLength/$MAX_TAB_LABEL_CHARS · 留空恢复：$fallbackHint",
                            color = PiWebPalette.TextMuted,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(input) }) {
                Text("保存")
            }
        },
        dismissButton = {
            Row {
                if (input.isNotEmpty()) {
                    TextButton(onClick = { input = "" }) {
                        Text("清空", color = PiWebPalette.TextMuted)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", color = PiWebPalette.TextMuted)
                }
            }
        },
    )
}
