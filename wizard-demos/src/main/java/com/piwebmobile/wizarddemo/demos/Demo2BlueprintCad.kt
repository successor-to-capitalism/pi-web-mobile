/**
 * Demo 2: Aerospace CAD / Technical Blueprint Schematic Initialization Page.
 *
 * Deep Prussian drafting navy canvas with orthogonal CAD grid, live animated architecture
 * topology canvas (HOST -> PROOT -> NODE:30141 -> WEB) with traveling data packets, precision
 * ruler scale, sharp wireframe actions, and fully automated pipeline telemetry.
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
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

private val CadBg = Color(0xFF071321)
private val CadPanel = Color(0xFF0B1C30)
private val CadGrid = Color(0xFF16324F)
private val CadLine = Color(0xFF38BDF8)
private val CadBright = Color(0xFFE0F2FE)
private val CadDim = Color(0xFF7CA5C8)
private val CadActive = Color(0xFF22D3EE)

@Composable
fun Demo2BlueprintCad(controller: WizardDemoController) {
    val infinite = rememberInfiniteTransition(label = "cadAnim")
    val packetT by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart),
        label = "cadPacket",
    )
    val radarPhase by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse),
        label = "cadPulse",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CadBg)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Background architectural CAD drafting grid + left ruler ticks
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minor = 24.dp.toPx()
            var x = 0f
            while (x < size.width) {
                val isMajor = ((x / minor).roundToInt() % 4) == 0
                drawLine(
                    color = CadGrid.copy(alpha = if (isMajor) 0.55f else 0.22f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = if (isMajor) 1f else 0.6f,
                )
                x += minor
            }
            var y = 0f
            while (y < size.height) {
                val isMajor = ((y / minor).roundToInt() % 4) == 0
                drawLine(
                    color = CadGrid.copy(alpha = if (isMajor) 0.55f else 0.22f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = if (isMajor) 1f else 0.6f,
                )
                // Left edge calibration tick
                drawLine(
                    color = CadLine.copy(alpha = if (isMajor) 0.55f else 0.25f),
                    start = Offset(0f, y),
                    end = Offset(if (isMajor) 10.dp.toPx() else 5.dp.toPx(), y),
                    strokeWidth = 1f,
                )
                y += minor
            }
            // Top-right blueprint registration crosshair
            val rx = size.width - 28.dp.toPx()
            val ry = 28.dp.toPx()
            drawCircle(
                color = CadLine.copy(alpha = 0.35f),
                radius = 10.dp.toPx(),
                center = Offset(rx, ry),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawLine(CadLine.copy(alpha = 0.35f), Offset(rx - 14.dp.toPx(), ry), Offset(rx + 14.dp.toPx(), ry), 1.dp.toPx())
            drawLine(CadLine.copy(alpha = 0.35f), Offset(rx, ry - 14.dp.toPx()), Offset(rx, ry + 14.dp.toPx()), 1.dp.toPx())
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 18.dp, top = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Blueprint Title Block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CadLine.copy(alpha = 0.65f))
                    .background(CadPanel.copy(alpha = 0.90f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "FIG 01 // WORKSTATION PROVISIONING",
                        color = CadLine,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                    )
                    Text(
                        text = "ARM64 · REV 2.0",
                        color = CadDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                }
                Text(
                    text = "PI-WEB CONTAINER BLUEPRINT",
                    color = CadBright,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Text(
                    text = "提供 Rootfs 后全自动部署：校验 → 解包 → 启动引擎 → 无感鉴权 → 打开工作区",
                    color = CadDim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }

            // Live Animated Architecture Pipeline Schematic
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CadGrid)
                    .background(CadPanel.copy(alpha = 0.85f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "TOPOLOGY // AUTO-PIPELINE",
                        color = CadDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.2.sp,
                    )
                    Text(
                        text = "${(controller.overallProgress * 100).roundToInt()}% · ${controller.stage.code}",
                        color = CadActive,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp),
                ) {
                    val nodes = 4
                    val boxW = 62.dp.toPx()
                    val boxH = 34.dp.toPx()
                    val cy = size.height * 0.5f
                    val margin = 4.dp.toPx()
                    val spacing = if (nodes > 1) (size.width - margin * 2 - boxW * nodes) / (nodes - 1) else 0f

                    val stageTier = when (controller.stage) {
                        WizardAutoStage.IDLE -> -1
                        WizardAutoStage.ACQUIRING, WizardAutoStage.VERIFYING -> 0
                        WizardAutoStage.EXTRACTING -> 1
                        WizardAutoStage.BOOTING_ENGINE -> 2
                        WizardAutoStage.AUTHENTICATING, WizardAutoStage.HANDOFF, WizardAutoStage.COMPLETED -> 3
                    }

                    for (i in 0 until nodes) {
                        val left = margin + i * (boxW + spacing)
                        val done = stageTier > i || controller.isCompleted
                        val active = stageTier == i && controller.isRunning
                        val strokeColor = when {
                            done -> CadActive
                            active -> CadBright
                            else -> CadGrid
                        }
                        if (done || active) {
                            drawRect(
                                color = strokeColor.copy(alpha = if (active) 0.16f * radarPhase else 0.12f),
                                topLeft = Offset(left, cy - boxH * 0.5f),
                                size = Size(boxW, boxH),
                            )
                        }
                        drawRect(
                            color = strokeColor,
                            topLeft = Offset(left, cy - boxH * 0.5f),
                            size = Size(boxW, boxH),
                            style = Stroke(width = if (active) 1.5.dp.toPx() else 1.dp.toPx()),
                        )

                        // Connecting bus + animated packet
                        if (i < nodes - 1) {
                            val x1 = left + boxW
                            val x2 = left + boxW + spacing
                            val linkLit = stageTier >= i && controller.stage != WizardAutoStage.IDLE
                            drawLine(
                                color = if (linkLit) CadLine else CadGrid,
                                start = Offset(x1, cy),
                                end = Offset(x2, cy),
                                strokeWidth = 1.dp.toPx(),
                            )
                            if (controller.isRunning && stageTier == i) {
                                val px = x1 + (x2 - x1) * packetT
                                drawRect(
                                    color = CadBright,
                                    topLeft = Offset(px - 3.dp.toPx(), cy - 3.dp.toPx()),
                                    size = Size(6.dp.toPx(), 6.dp.toPx()),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf("01 ROOTFS", "02 PROOT", "03 ENGINE", "04 WEB:30141").forEach { label ->
                        Text(
                            text = label,
                            color = CadDim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                        )
                    }
                }

                // Precision blueprint progress track
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                ) {
                    drawRect(color = CadGrid, size = size)
                    drawRect(
                        color = CadActive,
                        size = Size(size.width * controller.overallProgress, size.height),
                    )
                }
            }

            // Spec Matrix (2x2)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CadSpecCell("TARGET ABI", "ARM64-V8A", true, Modifier.weight(1f))
                CadSpecCell("STORAGE FREE", "42.84 GB", true, Modifier.weight(1f))
                CadSpecCell("LOOPBACK", "127.0.0.1:30141", controller.isCompleted, Modifier.weight(1f))
            }

            // Language Selector Row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "LOCALE // INTERFACE",
                    color = CadDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DEMO_LANGUAGES.forEach { lang ->
                        val selected = controller.selectedLang == lang.code
                        Box(
                            modifier = Modifier
                                .border(1.dp, if (selected) CadActive else CadGrid)
                                .background(if (selected) CadActive.copy(alpha = 0.22f) else CadPanel)
                                .clickable(enabled = !controller.isRunning) {
                                    controller.selectedLang = lang.code
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = lang.label,
                                color = if (selected) CadBright else CadDim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }

            // Manifest Source Input + Automated Actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CadGrid)
                    .background(CadPanel.copy(alpha = 0.90f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "SOURCE // ROOTFS MANIFEST OR ARCHIVE (.tar.zst / .tar.gz)",
                    color = CadLine,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CadGrid)
                        .background(CadBg)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = controller.manifestUrl,
                        onValueChange = { if (!controller.isRunning) controller.manifestUrl = it },
                        enabled = !controller.isRunning,
                        singleLine = true,
                        cursorBrush = SolidColor(CadActive),
                        textStyle = TextStyle(
                            color = CadBright,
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
                            .background(if (controller.isRunning) CadGrid else CadLine)
                            .clickable(enabled = !controller.isRunning) { controller.startOnlinePull() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "在线拉取 · 自动部署",
                            color = if (controller.isRunning) CadDim else CadBg,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .border(1.dp, if (controller.isRunning) CadGrid else CadLine)
                            .background(CadBg)
                            .clickable(enabled = !controller.isRunning) { controller.startLocalImport() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "导入本地包",
                            color = if (controller.isRunning) CadDim else CadBright,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Telemetry Log Strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CadGrid)
                    .background(CadBg.copy(alpha = 0.92f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "TELEMETRY // ${controller.stage.labelZh}",
                        color = CadLine,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (controller.isCompleted) {
                        Text(
                            text = "REPLAY ↻",
                            color = CadActive,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { controller.resetToIdle() },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                controller.logs.takeLast(6).forEach { line ->
                    Text(
                        text = line,
                        color = CadBright.copy(alpha = 0.82f),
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
private fun CadSpecCell(
    label: String,
    value: String,
    ok: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .border(1.dp, CadGrid)
            .background(CadPanel.copy(alpha = 0.90f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            color = CadDim,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
        )
        Text(
            text = value,
            color = if (ok) CadActive else CadBright,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
