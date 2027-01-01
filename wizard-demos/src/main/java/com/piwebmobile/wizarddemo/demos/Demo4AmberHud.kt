/**
 * Demo 4: Retro-Futuristic Amber Phosphor CRT / Avionics Telemetry HUD Initialization Page.
 *
 * Warm obsidian screen (`#0D0A06`) with classic amber phosphor glow (`#FFAA22`), animated
 * dual-arc orbital readiness gauge, live SHA-256 hex digest readout, corner HUD bracket ticks,
 * and fully automated post-Rootfs launch pipeline.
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.StrokeCap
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

private val HudBg = Color(0xFF0D0A06)
private val HudPanel = Color(0xFF16110A)
private val HudBorder = Color(0xFF3A2A14)
private val HudAmber = Color(0xFFFFAA22)
private val HudBright = Color(0xFFFFDC91)
private val HudDim = Color(0xFF9C7B47)

@Composable
fun Demo4AmberHud(controller: WizardDemoController) {
    val infinite = rememberInfiniteTransition(label = "hudAnim")
    val ringSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4800, easing = LinearEasing), RepeatMode.Restart),
        label = "hudRingSpin",
    )
    val glowPulse by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "hudPulse",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HudBg)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Outer Avionics HUD Corner Reticle Frame
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 10.dp.toPx()
            val arm = 18.dp.toPx()
            val stroke = 1.5.dp.toPx()
            val c = HudAmber.copy(alpha = 0.45f)
            // Top-left
            drawLine(c, Offset(pad, pad), Offset(pad + arm, pad), stroke)
            drawLine(c, Offset(pad, pad), Offset(pad, pad + arm), stroke)
            // Top-right
            drawLine(c, Offset(size.width - pad, pad), Offset(size.width - pad - arm, pad), stroke)
            drawLine(c, Offset(size.width - pad, pad), Offset(size.width - pad, pad + arm), stroke)
            // Bottom-left
            drawLine(c, Offset(pad, size.height - pad), Offset(pad + arm, size.height - pad), stroke)
            drawLine(c, Offset(pad, size.height - pad), Offset(pad, size.height - pad - arm), stroke)
            // Bottom-right
            drawLine(c, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - arm, size.height - pad), stroke)
            drawLine(c, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - arm), stroke)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top HUD Callsign Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "PI-WEB // AVIONICS BOOT HUD",
                        color = HudAmber,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.8.sp,
                    )
                    Text(
                        text = "ZERO-INTERVENTION AUTO LAUNCH SEQUENCE",
                        color = HudDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.2.sp,
                    )
                }
                Text(
                    text = "T+${"%.1f".format(controller.elapsedSec)}s",
                    color = HudBright,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Dual-Ring Telemetry Arc + Live Readouts
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HudPanel)
                    .border(1.dp, HudBorder)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier.size(92.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val outerPad = 4.dp.toPx()
                        val outerSize = Size(size.width - outerPad * 2, size.height - outerPad * 2)
                        drawArc(
                            color = HudBorder,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(outerPad, outerPad),
                            size = outerSize,
                            style = Stroke(width = 3.dp.toPx()),
                        )
                        drawArc(
                            color = HudAmber,
                            startAngle = -90f,
                            sweepAngle = 360f * controller.overallProgress,
                            useCenter = false,
                            topLeft = Offset(outerPad, outerPad),
                            size = outerSize,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Butt),
                        )
                        // Inner rotating radar arc
                        val innerPad = 14.dp.toPx()
                        val innerSize = Size(size.width - innerPad * 2, size.height - innerPad * 2)
                        drawArc(
                            color = HudBright.copy(alpha = if (controller.isRunning) glowPulse else 0.35f),
                            startAngle = ringSpin,
                            sweepAngle = if (controller.isRunning) 110f else 48f,
                            useCenter = false,
                            topLeft = Offset(innerPad, innerPad),
                            size = innerSize,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                        drawArc(
                            color = HudAmber.copy(alpha = 0.35f),
                            startAngle = ringSpin + 180f,
                            sweepAngle = 55f,
                            useCenter = false,
                            topLeft = Offset(innerPad, innerPad),
                            size = innerSize,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${(controller.overallProgress * 100).roundToInt()}%",
                            color = HudBright,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (controller.isCompleted) "LIVE" else if (controller.isRunning) "AUTO" else "STBY",
                            color = HudAmber,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            letterSpacing = 1.4.sp,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = controller.stage.code,
                        color = HudAmber,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                    )
                    Text(
                        text = controller.stage.labelZh,
                        color = HudBright,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "ABI: arm64-v8a  ·  FREE: 42.84 GB",
                        color = HudDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                    Text(
                        text = "SHA: ${controller.activeHashPreview}",
                        color = HudDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Language Strip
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
                            .border(1.dp, if (selected) HudAmber else HudBorder)
                            .background(if (selected) HudAmber.copy(alpha = 0.22f) else HudPanel)
                            .clickable(enabled = !controller.isRunning) {
                                controller.selectedLang = lang.code
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = lang.label,
                            color = if (selected) HudBright else HudDim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }

            // Rootfs Source Command Panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HudPanel)
                    .border(1.dp, HudBorder)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "PAYLOAD SOURCE // MANIFEST URL OR LOCAL ARCHIVE",
                    color = HudAmber,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HudBg)
                        .border(1.dp, HudBorder)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = controller.manifestUrl,
                        onValueChange = { if (!controller.isRunning) controller.manifestUrl = it },
                        enabled = !controller.isRunning,
                        singleLine = true,
                        cursorBrush = SolidColor(HudAmber),
                        textStyle = TextStyle(
                            color = HudBright,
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
                            .background(if (controller.isRunning) HudBorder else HudAmber)
                            .clickable(enabled = !controller.isRunning) { controller.startOnlinePull() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "▶ 在线拉取并自动启动",
                            color = if (controller.isRunning) HudDim else HudBg,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(0.9f)
                            .border(1.dp, if (controller.isRunning) HudBorder else HudAmber)
                            .background(HudBg)
                            .clickable(enabled = !controller.isRunning) { controller.startLocalImport() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "导入本地包",
                            color = if (controller.isRunning) HudDim else HudBright,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Automated Flight Checklist
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HudPanel)
                    .border(1.dp, HudBorder)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    WizardAutoStage.ACQUIRING,
                    WizardAutoStage.VERIFYING,
                    WizardAutoStage.EXTRACTING,
                    WizardAutoStage.BOOTING_ENGINE,
                    WizardAutoStage.AUTHENTICATING,
                    WizardAutoStage.HANDOFF,
                ).forEach { st ->
                    val done = controller.stage.index > st.index
                    val active = controller.stage == st
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${if (done) "◆" else if (active) "▸" else "◇"} ${st.labelZh}",
                            color = when {
                                done -> HudBright
                                active -> HudAmber
                                else -> HudDim
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = when {
                                done -> "PASS"
                                active -> "AUTO"
                                else -> "----"
                            },
                            color = when {
                                done -> HudBright
                                active -> HudAmber
                                else -> HudBorder
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Blackbox Event Feed
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF090704))
                    .border(1.dp, HudBorder)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "FLIGHT RECORDER // LOGS",
                        color = HudDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.4.sp,
                    )
                    if (controller.isCompleted) {
                        Text(
                            text = "[ REPLAY ]",
                            color = HudAmber,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { controller.resetToIdle() },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                controller.logs.takeLast(5).forEach { line ->
                    Text(
                        text = line,
                        color = HudAmber.copy(alpha = 0.82f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                    )
                }
            }
        }
    }
}
