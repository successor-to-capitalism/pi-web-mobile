/**
 * Keep-Alive Center screen combining non-root Doze/WakeLock/autostart controls,
 * Path A (zero-`su` copyable script + Thanox/Scene/NoActive/Hail guide), Path B (optional one-time `su`
 * with immediate revocation guide), and a red/green persistent-root risk indicator.
 */
package com.piwebmobile.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.engine.OneTimeRootApplyResult
import com.piwebmobile.engine.RootAuditState
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.piWebCardBorder
import com.piwebmobile.ui.theme.piWebCardColors
import kotlinx.coroutines.launch

/**
 * Dual-path Keep-Alive Center:
 * - Persistent Root Risk Traffic Light (red warning if permanent `su` grant detected, green if clean)
 * - Base non-root layer (specialUse FGS, battery optimization exemption, WakeLock, Boot autostart)
 * - Path A (Recommended Default, Zero `su`): Copyable shell commands + Thanox / Scene / NoActive / Hail guide
 * - Path B (Optional One-Time `su`): Applies persistent settings once, then guides immediate revocation
 */
@Composable
fun KeepAliveCenterScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val helper = container.keepAliveHelper
    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val rootAudit by helper.rootAudit.collectAsState()

    var ignoringBattery by remember { mutableStateOf(helper.isIgnoringBatteryOptimizations()) }
    var isAuditing by remember { mutableStateOf(false) }
    var isApplyingPathB by remember { mutableStateOf(false) }
    var showPathBConfirmDialog by remember { mutableStateOf(false) }
    var pathBResult by remember { mutableStateOf<OneTimeRootApplyResult?>(null) }

    val pathAScript = remember(helper.packageName) { helper.buildPathAShellScript() }

    // Probe persistent root status upon entering Keep-Alive Center
    LaunchedEffect(Unit) {
        ignoringBattery = helper.isIgnoringBatteryOptimizations()
        isAuditing = true
        helper.auditPersistentRootGrant()
        isAuditing = false
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "已复制保活脚本到剪贴板", Toast.LENGTH_SHORT).show()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = PiWebPalette.Bg, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回设置")
                    }
                    Text(
                        text = "保活中心（路径 A / B 融合）",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                HorizontalDivider(color = PiWebPalette.Border)
            }
        }

        SelectionContainer(
            modifier = Modifier.weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            // 1. Persistent Root Risk Traffic Light Card
            val isDanger = rootAudit.state == RootAuditState.PERSISTENT_ROOT_DETECTED
            val auditContainerColor = when (rootAudit.state) {
                RootAuditState.PERSISTENT_ROOT_DETECTED -> PiWebPalette.DangerBg
                RootAuditState.SAFE_NO_ROOT -> PiWebPalette.SuccessBg
                RootAuditState.UNCHECKED -> PiWebPalette.BgPanel
            }
            val auditContentColor = when (rootAudit.state) {
                RootAuditState.PERSISTENT_ROOT_DETECTED -> PiWebPalette.Danger
                RootAuditState.SAFE_NO_ROOT -> PiWebPalette.Success
                RootAuditState.UNCHECKED -> PiWebPalette.Text
            }
            val auditBorderColor = when (rootAudit.state) {
                RootAuditState.PERSISTENT_ROOT_DETECTED -> PiWebPalette.DangerBorder
                RootAuditState.SAFE_NO_ROOT -> PiWebPalette.SuccessBorder
                RootAuditState.UNCHECKED -> PiWebPalette.Border
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = auditContainerColor,
                    contentColor = auditContentColor,
                ),
                border = piWebCardBorder(auditBorderColor),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isDanger) Icons.Default.Warning else Icons.Default.Security,
                            contentDescription = null,
                        )
                        Text(
                            text = when (rootAudit.state) {
                                RootAuditState.PERSISTENT_ROOT_DETECTED -> "安全警告：检测到残余常驻 Root 权限"
                                RootAuditState.SAFE_NO_ROOT -> "安全：本 App 无常驻 Root 权限"
                                RootAuditState.UNCHECKED -> "正在自检 Root 授权状态..."
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(rootAudit.detail, style = MaterialTheme.typography.bodySmall)
                    if (isDanger) {
                        Text(
                            text = "风险说明：PRoot 容器内的 Node.js 与 AI Agent 进程和宿主 App 共享同一 Android UID。" +
                                "若本 App 长期保有无交互 su 权限，容器内失控脚本可能直接提权操作整个系统。" +
                                "请立即前往 Magisk / KernelSU / APatch 撤销 ${helper.packageName} 的 Root 授权！",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (isAuditing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isAuditing = true
                                ignoringBattery = helper.isIgnoringBatteryOptimizations()
                                helper.auditPersistentRootGrant()
                                isAuditing = false
                            }
                        },
                        enabled = !isAuditing,
                    ) {
                        Text("重新检测 Root 授权状态")
                    }
                }
            }

            // 2. Base Non-Root Keep-Alive Layer
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("基础保活层（免 Root，始终生效）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "EngineService 已声明 specialUse 前台服务（规避 Android 15 dataSync 6 小时限制）并运行 5 秒 Basic Auth Watchdog。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("忽略电池优化（Doze 白名单）", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = if (ignoringBattery) "已加入系统白名单" else "尚未忽略电池优化（建议开启）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(helper.createIgnoreBatteryOptimizationsIntent())
                                }
                            },
                        ) {
                            Text("去设置")
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("持有 PARTIAL_WAKE_LOCK", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "熄屏期间保持 CPU 活跃以维持长对话流",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings?.keepWakeLock ?: true,
                            onCheckedChange = { enabled ->
                                scope.launch { container.preferencesStore.setKeepWakeLock(enabled) }
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("开机自动拉起引擎", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "通过 BootReceiver 在设备重启后自动恢复服务",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings?.autoStartOnBoot ?: false,
                            onCheckedChange = { enabled ->
                                scope.launch { container.preferencesStore.setAutoStartOnBoot(enabled) }
                            },
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(helper.createAppDetailsSettingsIntent()) }
                        },
                    ) {
                        Text("打开系统应用详情（设置无限制后台/自启动）")
                    }
                }
            }

            // 3. Path A: Recommended Default (Zero su)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("路径 A（默认推荐 · 零 su）：外部工具持久化保活指南", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "本 App 全程保持普通 Android UID，不申请 Root。请复制以下整段持久化命令，粘贴到您信任的 MT 管理器终端 / Termux(su) / ADB / Shizuku 中执行一次即可：",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Surface(
                        color = PiWebPalette.BgPanel,
                        border = piWebCardBorder(),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = pathAScript,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Button(
                        onClick = { copyToClipboard("Pi-Web Keep-Alive Script", pathAScript) },
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                        Text("一键复制整段 Shell 脚本")
                    }

                    HorizontalDivider()
                    Text("外部 Root 保活工具配置建议", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "• Thanox（灭霸）：在「后台启动/后台限制/乖巧模式/移花接木」中将 ${helper.packageName} 设为允许后台运行与进程锁定，不要勾选智能冻结。\n" +
                            "• Scene：在「应用偏见/后台管理」中将本 App 设为白名单与后台常驻。\n" +
                            "• NoActive / 墓碑（Tombstone）：将 ${helper.packageName} 加入永不冻结白名单，避免切后台后 PRoot/Node 被 SIGSTOP 挂起。\n" +
                            "• Hail（雹）：确保本 App 未加入冻结列表。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // 4. Path B: Optional One-Time su (Revoke Immediately)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = piWebCardColors(PiWebPalette.BgSubtle),
                border = piWebCardBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("路径 B（可选）：一次性应用 Root 保活配置（用完即撤）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "若已 Root 且希望省去手动复制命令，可点击下方按钮一次性写入上述持久化参数（Phantom Process Killer 解限、Doze 白名单与 AppOps；绝不启动常驻 Root 守护或 oom_score_adj 轮询）。执行完成后请立刻撤销本 App 的 Root 授权。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (isApplyingPathB) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Button(
                        onClick = { showPathBConfirmDialog = true },
                        enabled = !isApplyingPathB,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary,
                        ),
                    ) {
                        Text("一次性自动执行持久化保活命令")
                    }
                }
            }

            Spacer(modifier = Modifier.height(64.dp))
            }
        }
    }

    if (showPathBConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPathBConfirmDialog = false },
            title = { Text("确认执行一次性 Root 配置？") },
            text = {
                Text(
                    "即将通过 su 执行 9 条持久化系统解限命令（与路径 A 脚本完全一致）。\n\n" +
                        "安全提示：若 Root 管理器支持“仅本次允许”，请优先选择“仅本次”；若授予了永久权限，执行完毕后请务必立即撤销！",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPathBConfirmDialog = false
                        scope.launch {
                            isApplyingPathB = true
                            container.preferencesStore.setHasEverUsedOneTimeSu(true)
                            pathBResult = helper.applyOneTimeRootKeepAlive()
                            ignoringBattery = helper.isIgnoringBatteryOptimizations()
                            isApplyingPathB = false
                        }
                    },
                ) {
                    Text("确认执行")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPathBConfirmDialog = false }) {
                    Text("取消")
                }
            },
        )
    }

    val applied = pathBResult
    if (applied != null) {
        AlertDialog(
            onDismissRequest = { pathBResult = null },
            title = {
                Text(if (applied.success) "持久化保活配置已写入 — 请立即撤销 Root" else "执行完成（部分命令返回非零）")
            },
            text = {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("退出码：${applied.exitCode}")
                        if (applied.stderr.isNotBlank()) {
                            Text(
                                text = applied.stderr.take(400),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                        HorizontalDivider()
                        Text(
                            text = "请立即前往 Root 管理器撤销 ${helper.packageName} 的 Root 授权：",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "• Magisk：打开 Magisk -> 超级用户 -> 关闭 Pi-Web Mobile 开关\n" +
                                "• KernelSU：打开 KernelSU -> 超级用户 -> 找到 Pi-Web Mobile -> 关闭超级用户权限\n" +
                                "• APatch：打开 APatch -> 超级用户 -> 找到 Pi-Web Mobile -> 取消授予 Root 权限\n\n" +
                                "撤销后点击下方按钮复检，顶部卡片变绿即表示已回归零 Root 安全状态。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pathBResult = null
                        scope.launch {
                            isAuditing = true
                            helper.auditPersistentRootGrant()
                            isAuditing = false
                        }
                    },
                ) {
                    Text("我已撤销，重新检测 Root 状态")
                }
            },
            dismissButton = {
                TextButton(onClick = { pathBResult = null }) {
                    Text("稍后")
                }
            },
        )
    }
}
