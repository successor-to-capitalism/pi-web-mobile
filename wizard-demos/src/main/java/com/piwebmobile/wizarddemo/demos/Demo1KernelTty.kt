/**
 * Demo 1: Linux Kernel / systemd TTY Console Initialization Page.
 *
 * Obsidian terminal canvas with subtle scanline sweep, live systemd-style `[  OK  ]` environment
 * probe checks, inline manifest URL prompt, sharp bracketed CLI actions, animated ASCII block
 * progress bar, and live automated pipeline stream (fetch -> verify -> unpack -> auto-boot -> web).
 */
package com.piwebmobile.wizarddemo.demos

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.wizarddemo.DEMO_LANGUAGES
import com.piwebmobile.wizarddemo.WizardAutoStage
import com.piwebmobile.wizarddemo.WizardDemoController
import kotlin.math.roundToInt

private val TtyBg = Color(0xFF080A0C)
private val TtySurface = Color(0xFF0E1217)
private val TtyBorder = Color(0xFF1F2A33)
private val TtyGreen = Color(0xFF34D399)
private val TtyCyan = Color(0xFF67E8F9)
private val TtyAmber = Color(0xFFFBBF24)
private val TtyInk = Color(0xFFE6EDF3)
private val TtyMuted = Color(0xFF7D8590)

@Composable
fun Demo1KernelTty(controller: WizardDemoController) {
    val infinite = rememberInfiniteTransition(label = "ttyAnim")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "ttyCursor",
    )
    val scanY by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "ttyScan",
    )

    val stages = listOf(
        WizardAutoStage.ACQUIRING to "FETCH_ROOTFS",
        WizardAutoStage.VERIFYING to "SHA256_VERIFY",
        WizardAutoStage.EXTRACTING to "PROOT_UNPACK",
        WizardAutoStage.BOOTING_ENGINE to "AUTO_ENGINE_UP",
        WizardAutoStage.AUTHENTICATING to "COOKIE_BRIDGE",
        WizardAutoStage.HANDOFF to "OPEN_127.0.0.1",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TtyBg)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Subtle CRT scanline texture & slow phosphor sweep
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 4.dp.toPx()
            var y = 0f
            while (y < size.height) {
                drawLine(
                    color = Color.White.copy(alpha = 0.018f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
                y += step
            }
            val sweepPos = size.height * scanY
            drawLine(
                color = TtyGreen.copy(alpha = 0.14f),
                start = Offset(0f, sweepPos),
                end = Offset(size.width, sweepPos),
                strokeWidth = 2.dp.toPx(),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Top TTY Kernel Header
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "PI-WEB MOBILE // INITRAMFS TTY0",
                        color = TtyGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                    )
                    Text(
                        text = if (controller.isRunning) "RUNNING" else if (controller.isCompleted) "ONLINE" else "READY",
                        color = if (controller.isRunning) TtyAmber else TtyGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(TtyBorder),
                )
                Text(
                    text = "Debian Bookworm ARM64 · Pure PRoot · Zero-Touch Auto-Boot",
                    color = TtyMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
            }

            // Inline Language Flags
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LANG=",
                    color = TtyMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
                DEMO_LANGUAGES.forEach { lang ->
                    val selected = controller.selectedLang == lang.code
                    Text(
                        text = if (selected) "[${lang.label}]" else lang.label,
                        color = if (selected) TtyBg else TtyMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .background(if (selected) TtyGreen else Color.Transparent)
                            .clickable(enabled = !controller.isRunning) {
                                controller.selectedLang = lang.code
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }

            // Systemd-style Preflight Block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TtySurface)
                    .border(1.dp, TtyBorder)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                TtyStatusLine("  OK  ", TtyGreen, "Host ABI verified: arm64-v8a (64-bit)")
                TtyStatusLine("  OK  ", TtyGreen, "Private storage available: 42.84 GB free")
                TtyStatusLine(
                    tag = if (controller.isCompleted) "  OK  " else " AUTO ",
                    tagColor = if (controller.isCompleted) TtyGreen else TtyCyan,
                    message = "Pipeline: Rootfs -> PRoot -> Auth -> Open Web",
                )
            }

            // Rootfs Source Prompt
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "root@pi-mobile:~# ",
                        color = TtyGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "bootstrap --auto-launch",
                        color = TtyInk,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                    Text(
                        text = " █",
                        color = TtyGreen.copy(alpha = cursorAlpha),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TtySurface)
                        .border(1.dp, if (controller.isRunning) TtyBorder else TtyGreen.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = controller.manifestUrl,
                        onValueChange = { if (!controller.isRunning) controller.manifestUrl = it },
                        enabled = !controller.isRunning,
                        singleLine = true,
                        cursorBrush = SolidColor(TtyGreen),
                        textStyle = TextStyle(
                            color = TtyInk,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(if (controller.isRunning) TtyBorder else TtyGreen)
                            .clickable(enabled = !controller.isRunning) { controller.startOnlinePull() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "[ 1. 在线拉取并自动启动 ]",
                            color = if (controller.isRunning) TtyMuted else TtyBg,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(TtySurface)
                            .border(1.dp, if (controller.isRunning) TtyBorder else TtyCyan)
                            .clickable(enabled = !controller.isRunning) { controller.startLocalImport() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "[ 2. 导入本地包 ]",
                            color = if (controller.isRunning) TtyMuted else TtyCyan,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Automated Pipeline Checklist + ASCII Progress Meter
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TtySurface)
                    .border(1.dp, TtyBorder)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val pct = (controller.overallProgress * 100f).roundToInt().coerceIn(0, 100)
                val filledBlocks = (controller.overallProgress * 22f).roundToInt().coerceIn(0, 22)
                val asciiBar = "█".repeat(filledBlocks) + "░".repeat(22 - filledBlocks)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "[$asciiBar] ${pct}%",
                        color = TtyGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${controller.speedLabel} · +${"%.1f".format(controller.elapsedSec)}s",
                        color = TtyCyan,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                }

                stages.forEach { (st, codeName) ->
                    val done = controller.stage.index > st.index
                    val active = controller.stage == st
                    val tag = when {
                        done -> " DONE "
                        active -> " EXEC "
                        else -> " WAIT "
                    }
                    val color = when {
                        done -> TtyGreen
                        active -> TtyAmber
                        else -> TtyMuted
                    }
                    TtyStatusLine(
                        tag = tag,
                        tagColor = color,
                        message = "$codeName  ·  ${st.labelZh}",
                        dim = !done && !active,
                    )
                }
            }

            // Live Scrolling Boot Journal
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF050708))
                    .border(1.dp, TtyBorder)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "JOURNALCTL // LIVE STREAM",
                        color = TtyMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.2.sp,
                    )
                    if (controller.isCompleted) {
                        Text(
                            text = "[ REPLAY ]",
                            color = TtyGreen,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { controller.resetToIdle() },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                controller.logs.takeLast(8).forEach { line ->
                    Text(
                        text = line,
                        color = when {
                            line.startsWith("[done]") -> TtyGreen
                            line.startsWith("[pty]") || line.startsWith("[nav]") -> TtyCyan
                            line.startsWith("[chk]") -> TtyAmber
                            else -> TtyInk.copy(alpha = 0.85f)
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TtyStatusLine(
    tag: String,
    tagColor: Color,
    message: String,
    dim: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "[",
            color = TtyMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
        )
        Text(
            text = tag,
            color = tagColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "] ",
            color = TtyMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
        )
        Text(
            text = message,
            color = if (dim) TtyMuted else TtyInk,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
