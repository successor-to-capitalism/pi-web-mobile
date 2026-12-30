/**
 * First-launch initialization wizard and engine diagnostic console.
 *
 * Checks ARM64 ABI and free space, downloads/imports Rootfs (supporting `.tar.xz`/`.tar.gz`/`.zip`),
 * displays smoke-test & Basic Auth status, and provides selectable/copyable logs and errors.
 */
package com.piwebmobile.ui.wizard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.piwebmobile.app.AppContainer
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.engine.RootfsInstallState
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.piWebCardBorder
import com.piwebmobile.ui.theme.piWebCardColors
import kotlinx.coroutines.launch

@Composable
fun BootWizardScreen(
    container: AppContainer,
    onReadyContinue: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val installState by container.rootfsManager.state.collectAsState()
    val engineStatus by EngineStateHolder.status.collectAsState()
    val recentLogs by container.logStore.recentLines.collectAsState()

    var manifestUrlInput by remember(settings?.manifestUrl) {
        mutableStateOf(settings?.manifestUrl.orEmpty())
    }
    var isInstalled by remember(installState) {
        mutableStateOf(container.rootfsManager.isInstalled())
    }

    val isArm64 = remember { Build.SUPPORTED_ABIS.any { it == "arm64-v8a" } }
    val freeGb = remember(installState) {
        container.rootfsManager.availableStorageBytes() / (1024.0 * 1024.0 * 1024.0)
    }

    val isBusy = installState is RootfsInstallState.FetchingManifest ||
        installState is RootfsInstallState.Downloading ||
        installState is RootfsInstallState.Verifying ||
        installState is RootfsInstallState.Extracting ||
        installState is RootfsInstallState.SmokeTesting

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
    }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    container.rootfsManager.installOrUpdateFromSafUri(
                        uri = uri,
                        onBeforeSwapStopEngine = { EngineService.stop(context) },
                    )
                }.onSuccess {
                    isInstalled = container.rootfsManager.isInstalled()
                    EngineService.start(context)
                }
            }
        }
    }

    Scaffold(containerColor = PiWebPalette.Bg) { innerPadding ->
        SelectionContainer {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Pi-Web Mobile 初始化与引擎控制台",
                    style = MaterialTheme.typography.headlineSmall,
                )

                // 1. Environment Check Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("1. 运行环境检查", style = MaterialTheme.typography.titleMedium)
                        Text("架构支持：${if (isArm64) "arm64-v8a (OK)" else "不支持 (${Build.SUPPORTED_ABIS.joinToString()})"}")
                        Text("私有目录可用空间：${"%.2f".format(freeGb)} GB（建议 >= 2.00 GB）")
                        Text("Rootfs 状态：${if (isInstalled) "已安装 (${settings?.rootfsMeta?.rootfsVersion?.ifEmpty { "debian-pi" }})" else "未安装"}")
                        if (settings?.rootfsMeta?.nodeVersion?.isNotEmpty() == true) {
                            Text("Node: ${settings?.rootfsMeta?.nodeVersion} · pi-web: ${settings?.rootfsMeta?.piWebVersion}")
                        }
                    }
                }

                // 2. Rootfs Acquisition Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("2. 获取 Debian Bookworm ARM64 Rootfs", style = MaterialTheme.typography.titleMedium)
                        DisableSelection {
                            OutlinedTextField(
                                value = manifestUrlInput,
                                onValueChange = { manifestUrlInput = it },
                                label = { Text("GitHub Releases manifest.json URL") },
                                placeholder = { Text("https://github.com/<owner>/<repo>/releases/latest/download/manifest.json") },
                                singleLine = true,
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            text = "支持直接导入 .tar.xz / .tar.gz，或从 GitHub Actions 下载的产物 .zip（自动解压内部 rootfs-arm64.tar.xz）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            container.rootfsManager.installOrUpdateFromManifest(
                                                manifestUrl = manifestUrlInput,
                                                onBeforeSwapStopEngine = { EngineService.stop(context) },
                                            )
                                        }.onSuccess {
                                            isInstalled = container.rootfsManager.isInstalled()
                                            EngineService.start(context)
                                        }
                                    }
                                },
                                enabled = !isBusy && isArm64 && manifestUrlInput.trim().startsWith("http"),
                            ) {
                                Text(if (isInstalled) "在线更新 Rootfs" else "下载并安装")
                            }
                            OutlinedButton(
                                onClick = { safPicker.launch(arrayOf("*/*")) },
                                enabled = !isBusy && isArm64,
                            ) {
                                Text("本地导入 .tar.xz / .zip")
                            }
                        }

                        InstallProgressSection(
                            state = installState,
                            onCopyError = { errText -> copyText("Rootfs Error", errText) },
                        )
                    }
                }

                // 3. Engine & Auth Verification Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(PiWebPalette.BgSubtle),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("3. 底座引擎与 PI_WEB_PASSWORD 鉴权状态", style = MaterialTheme.typography.titleMedium)
                        Text("阶段：${engineStatus.phase} · ${engineStatus.detail}")
                        Text(
                            "PID: ${engineStatus.pid ?: "-"} · 内存: ${engineStatus.memoryMb?.let { "$it MB" } ?: "-"} · 自动恢复次数: ${engineStatus.restartCount}"
                        )
                        Text(
                            "Basic Auth 探活：${if (engineStatus.lastAuthProbeOk) "通过" else "未就绪"} · 无凭据拦截：${
                                when (engineStatus.unauthenticatedRejectedOk) {
                                    true -> "已拦截 (安全)"
                                    false -> "未拦截 (异常)"
                                    null -> "待检测"
                                }
                            }"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { EngineService.start(context) },
                                enabled = isInstalled && !isBusy,
                            ) {
                                Text("启动引擎")
                            }
                            OutlinedButton(
                                onClick = { EngineService.restart(context) },
                                enabled = isInstalled && !isBusy,
                            ) {
                                Text("重启")
                            }
                            OutlinedButton(
                                onClick = { EngineService.stop(context) },
                                enabled = engineStatus.phase != EnginePhase.STOPPED,
                            ) {
                                Text("停止")
                            }
                            OutlinedButton(
                                onClick = { EngineService.probeNow(context) },
                                enabled = engineStatus.phase == EnginePhase.RUNNING,
                            ) {
                                Text("鉴权自检")
                            }
                        }
                        if (engineStatus.phase == EnginePhase.RUNNING) {
                            Button(
                                onClick = onReadyContinue,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("进入 GeckoView 多标签工作区")
                            }
                        }
                    }
                }

                // 4. Recent Engine Logs
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = piWebCardColors(),
                    border = piWebCardBorder(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val displayLogs = if (recentLogs.isEmpty()) {
                            "(暂无日志)"
                        } else {
                            recentLogs.takeLast(80).joinToString("\n")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Engine Logs (可长按选中或一键复制)",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { copyText("Engine Logs", displayLogs) },
                                enabled = recentLogs.isNotEmpty(),
                            ) {
                                Text("复制日志")
                            }
                        }
                        HorizontalDivider()
                        Text(
                            text = displayLogs,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun InstallProgressSection(
    state: RootfsInstallState,
    onCopyError: (String) -> Unit,
) {
    when (state) {
        RootfsInstallState.Idle -> Unit
        is RootfsInstallState.FetchingManifest -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("正在拉取 manifest.json...")
        }

        is RootfsInstallState.Downloading -> {
            if (state.totalBytes > 0L) {
                val fraction = (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                val mbDone = state.downloadedBytes / (1024.0 * 1024.0)
                val mbTotal = state.totalBytes / (1024.0 * 1024.0)
                Text("${if (state.resumed) "断点续传中" else "下载中"}：${"%.1f".format(mbDone)} / ${"%.1f".format(mbTotal)} MB (${(fraction * 100).toInt()}%)")
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("已读取 ${"%.1f".format(state.downloadedBytes / (1024.0 * 1024.0))} MB...")
            }
        }

        is RootfsInstallState.Verifying -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(state.message)
        }

        is RootfsInstallState.Extracting -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("解压阶段：${state.stage} ${state.detail}".trim())
        }

        is RootfsInstallState.SmokeTesting -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(state.message)
        }

        is RootfsInstallState.Ready -> {
            Text(
                text = "安装完成：${state.meta.rootfsVersion} (Node ${state.meta.nodeVersion}, pi-web ${state.meta.piWebVersion})",
                color = MaterialTheme.colorScheme.primary,
            )
        }

        is RootfsInstallState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "失败：${state.message}",
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { onCopyError(state.message) }) {
                    Text("复制报错信息")
                }
            }
        }
    }
}
