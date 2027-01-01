/**
 * Demo 5: Cyber-Brutalist PCB Matrix Initialization Page.
 *
 * Stark high-contrast matte graphite (`#0E0E0E`), crisp 2dp borders, electric acid-lime (`#C6FF00`)
 * accent blocks, oversized monospace numeric percentage hero, animated PCB bus signal matrix,
 * and zero-touch automated pipeline from Rootfs acquisition straight to opening Pi-Web.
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

private val BrutBg = Color(0xFF0E0E0E)
private val BrutCard = Color(0xFF161616)
private val BrutLine = Color(0xFF2D2D2D)
private val BrutLime = Color(0xFFC6FF00)
private val BrutWhite = Color(0xFFFAFAFA)
private val BrutMuted = Color(0xFF8C8C8C)

@Composable
fun Demo5BrutalistMatrix(controller: WizardDemoController) {
    val infinite = rememberInfiniteTransition(label = "brutAnim")
    val busShift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "brutBus",
    )

    val pct = (controller.overallProgress * 100f).roundToInt().coerceIn(0, 100)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrutBg)
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Stark Brutalist Hero Slab with Oversized Monospace Percentage + Live PCB Trace
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, if (controller.isRunning || controller.isCompleted) BrutLime else BrutWhite)
                .background(BrutCard)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .background(BrutLime)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "PI-WEB // BOOTSTRAP",
                            color = BrutBg,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.2.sp,
                        )
                    }
                    Text(
                        text = "AUTO-INIT\nWORKSTATION",
                        color = BrutWhite,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 22.sp,
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "%03d".format(pct),
                        color = BrutLime,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 38.sp,
                    )
                    Text(
                        text = controller.stage.code,
                        color = BrutMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.sp,
                    )
                }
            }

            // Animated PCB Signal Bus Strip (10 parallel micro-traces with moving lime pulses)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
            ) {
                val lanes = 5
                val laneH = size.height / lanes
                val filledW = size.width * controller.overallProgress
                for (lane in 0 until lanes) {
                    val y = laneH * lane + laneH * 0.5f
                    drawLine(
                        color = BrutLine,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                    if (filledW > 2f) {
                        drawLine(
                            color = BrutLime.copy(alpha = 0.65f),
                            start = Offset(0f, y),
                            end = Offset(filledW, y),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                    }
                    val phase = (busShift + lane * 0.19f) % 1f
                    val px = size.width * phase
                    val blockW = if (controller.isRunning) 18.dp.toPx() else 6.dp.toPx()
                    drawRect(
                        color = if (controller.isRunning || controller.isCompleted) BrutLime else BrutWhite.copy(alpha = 0.35f),
                        topLeft = Offset((px - blockW * 0.5f).coerceIn(0f, size.width - blockW), y - 2.dp.toPx()),
                        size = Size(blockW, 4.dp.toPx()),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = controller.stage.labelZh,
                    color = BrutWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = controller.speedLabel,
                    color = BrutLime,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Brutalist Grid Spec Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BrutLine)
                .background(BrutCard),
        ) {
            BrutGridCell("ABI", "ARM64-V8A", Modifier.weight(1f))
            Box(modifier = Modifier.height(44.dp).background(BrutLine).padding(horizontal = 0.5.dp))
            BrutGridCell("FREE", "42.84 GB", Modifier.weight(1f))
            Box(modifier = Modifier.height(44.dp).background(BrutLine).padding(horizontal = 0.5.dp))
            BrutGridCell("MODE", "FULL AUTO", Modifier.weight(1f))
        }

        // Language Matrix Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DEMO_LANGUAGES.forEach { lang ->
                val selected = controller.selectedLang == lang.code
                Box(
                    modifier = Modifier
                        .border(1.dp, if (selected) BrutLime else BrutLine)
                        .background(if (selected) BrutLime else BrutCard)
                        .clickable(enabled = !controller.isRunning) {
                            controller.selectedLang = lang.code
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = lang.label,
                        color = if (selected) BrutBg else BrutMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Rootfs Input + High-Contrast Action Slabs
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BrutLine)
                .background(BrutCard)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "01 / ROOTFS MANIFEST OR ARCHIVE (.tar.zst / .tar.gz)",
                color = BrutMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BrutBg)
                    .border(1.dp, BrutLine)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                BasicTextField(
                    value = controller.manifestUrl,
                    onValueChange = { if (!controller.isRunning) controller.manifestUrl = it },
                    enabled = !controller.isRunning,
                    singleLine = true,
                    cursorBrush = SolidColor(BrutLime),
                    textStyle = TextStyle(
                        color = BrutWhite,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (controller.isRunning) BrutLine else BrutLime)
                    .clickable(enabled = !controller.isRunning) { controller.startOnlinePull() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "PULL ONLINE ROOTFS → AUTO BOOT & OPEN WEB",
                    color = if (controller.isRunning) BrutMuted else BrutBg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, if (controller.isRunning) BrutLine else BrutWhite)
                    .background(BrutBg)
                    .clickable(enabled = !controller.isRunning) { controller.startLocalImport() }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "IMPORT LOCAL ARCHIVE → AUTO BOOT & OPEN WEB",
                    color = if (controller.isRunning) BrutMuted else BrutWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Automated Stage Matrix (2 columns x 3 rows)
        val stagePairs = listOf(
            WizardAutoStage.ACQUIRING to WizardAutoStage.VERIFYING,
            WizardAutoStage.EXTRACTING to WizardAutoStage.BOOTING_ENGINE,
            WizardAutoStage.AUTHENTICATING to WizardAutoStage.HANDOFF,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            stagePairs.forEach { (left, right) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BrutStageBlock(left, controller.stage, Modifier.weight(1f))
                    BrutStageBlock(right, controller.stage, Modifier.weight(1f))
                }
            }
        }

        // Raw Output Stream
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BrutLine)
                .background(Color(0xFF090909))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "STDOUT // PIPELINE",
                    color = BrutMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (controller.isCompleted) {
                    Text(
                        text = "[ REPLAY ]",
                        color = BrutLime,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.clickable { controller.resetToIdle() },
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            controller.logs.takeLast(5).forEach { line ->
                Text(
                    text = line,
                    color = if (line.startsWith("[done]")) BrutLime else BrutWhite.copy(alpha = 0.8f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun BrutGridCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = BrutMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
        )
        Text(
            text = value,
            color = BrutWhite,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BrutStageBlock(
    stage: WizardAutoStage,
    current: WizardAutoStage,
    modifier: Modifier = Modifier,
) {
    val done = current.index > stage.index
    val active = current == stage
    Column(
        modifier = modifier
            .border(1.dp, if (done || active) BrutLime else BrutLine)
            .background(if (active) BrutLime.copy(alpha = 0.14f) else BrutCard)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "0${stage.index}",
                color = if (done || active) BrutLime else BrutMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = when {
                    done -> "OK"
                    active -> "RUN"
                    else -> "--"
                },
                color = if (done || active) BrutLime else BrutMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = stage.labelZh,
            color = if (done || active) BrutWhite else BrutMuted,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
