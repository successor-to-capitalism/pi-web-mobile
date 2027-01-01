/**
 * Demo 3: Industrial Hardware Synth Deck / Modular Instrument Initialization Page.
 *
 * Inspired by precision anodized hardware instruments: matte charcoal chassis (`#141416`),
 * international signal orange (`#FF4D00`) primary trigger, tactile segmented LED level meter,
 * real-time oscilloscope waveform monitor, recessed screw-mount details, and zero-touch
 * automated boot sequence (Rootfs -> Verify -> PRoot -> Auto-Engine -> Auto-Open Web).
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Path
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
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private val DeckBg = Color(0xFF141416)
private val DeckModule = Color(0xFF1D1E22)
private val DeckWell = Color(0xFF101113)
private val DeckBorder = Color(0xFF2E3037)
private val DeckOrange = Color(0xFFFF4D00)
private val DeckMint = Color(0xFF2DD4BF)
private val DeckIvory = Color(0xFFF3F4F6)
private val DeckSub = Color(0xFF9CA3AF)

@Composable
fun Demo3HardwareDeck(controller: WizardDemoController) {
    val infinite = rememberInfiniteTransition(label = "deckAnim")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "deckWave",
    )
    val ledBlink by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(640, easing = LinearEasing), RepeatMode.Reverse),
        label = "deckLed",
    )

    val pipelineSteps = listOf(
        WizardAutoStage.ACQUIRING to "01 FETCH",
        WizardAutoStage.VERIFYING to "02 SHA256",
        WizardAutoStage.EXTRACTING to "03 UNPACK",
        WizardAutoStage.BOOTING_ENGINE to "04 ENGINE",
        WizardAutoStage.AUTHENTICATING to "05 AUTH",
        WizardAutoStage.HANDOFF to "06 OPEN",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DeckBg)
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Instrument Faceplate Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DeckModule)
                .border(1.dp, DeckBorder)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val indicatorColor = when {
                        controller.isCompleted -> DeckMint
                        controller.isRunning -> DeckOrange
                        else -> DeckSub
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                indicatorColor.copy(alpha = if (controller.isRunning) ledBlink else 1f),
                            ),
                    )
                    Text(
                        text = "PW-01 // INIT DECK",
                        color = DeckIvory,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                    )
                }
                Text(
                    text = "ARM64 · AUTO-RUN",
                    color = DeckOrange,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
            }

            // Recessed OLED Oscilloscope Strip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .background(DeckWell)
                    .border(1.dp, DeckBorder)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val midY = size.height * 0.5f
                    drawLine(
                        color = DeckBorder.copy(alpha = 0.6f),
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 1f,
                    )
                    val path = Path()
                    val amp = when {
                        controller.isRunning -> size.height * 0.34f
                        controller.isCompleted -> size.height * 0.14f
                        else -> size.height * 0.06f
                    }
                    val freq = if (controller.isRunning) 4.2f else 2.0f
                    val samples = 72
                    for (i in 0..samples) {
                        val x = size.width * (i / samples.toFloat())
                        val theta = (i / samples.toFloat()) * (2f * PI.toFloat()) * freq + wavePhase
                        val harmonic = sin(theta) * 0.72f + sin(theta * 2.3f) * 0.28f
                        val y = midY + harmonic * amp
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = if (controller.isCompleted) DeckMint else DeckOrange,
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                }
                Text(
                    text = controller.stage.labelZh,
                    color = DeckIvory.copy(alpha = 0.9f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Text(
                    text = "${(controller.overallProgress * 100).roundToInt()}%",
                    color = if (controller.isCompleted) DeckMint else DeckOrange,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }

            // Segmented LED Meter (20 discrete hardware segments)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val totalSegs = 20
                val litSegs = (controller.overallProgress * totalSegs).roundToInt().coerceIn(0, totalSegs)
                for (i in 0 until totalSegs) {
                    val lit = i < litSegs
                    val segColor = when {
                        !lit -> DeckWell
                        i >= 16 -> DeckMint
                        else -> DeckOrange
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .background(segColor)
                            .border(0.5.dp, DeckBorder),
                    )
                }
            }
        }

        // Hardware Status Dip Switches (3 compact readouts)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DeckTelemetryTile("ABI", "ARM64", DeckMint, Modifier.weight(1f))
            DeckTelemetryTile("DISK", "42.8 GB", DeckIvory, Modifier.weight(1f))
            DeckTelemetryTile("RATE", controller.speedLabel, DeckOrange, Modifier.weight(1f))
        }

        // Tactile Keycap Language Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DeckModule)
                .border(1.dp, DeckBorder)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "LOCALE SELECT",
                color = DeckSub,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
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
                            .background(if (selected) DeckIvory else DeckWell)
                            .border(1.dp, if (selected) DeckIvory else DeckBorder)
                            .clickable(enabled = !controller.isRunning) {
                                controller.selectedLang = lang.code
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = lang.label,
                            color = if (selected) DeckBg else DeckSub,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // Rootfs Input Module + Tactile Trigger Keys
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DeckModule)
                .border(1.dp, DeckBorder)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "ROOTFS SOURCE",
                    color = DeckSub,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.4.sp,
                )
                Text(
                    text = "自动启动引擎并进入网页",
                    color = DeckMint,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DeckWell)
                    .border(1.dp, DeckBorder)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                BasicTextField(
                    value = controller.manifestUrl,
                    onValueChange = { if (!controller.isRunning) controller.manifestUrl = it },
                    enabled = !controller.isRunning,
                    singleLine = true,
                    cursorBrush = SolidColor(DeckOrange),
                    textStyle = TextStyle(
                        color = DeckIvory,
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
                        .weight(1.2f)
                        .background(if (controller.isRunning) DeckBorder else DeckOrange)
                        .clickable(enabled = !controller.isRunning) { controller.startOnlinePull() }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "在线拉取 · 一键启动",
                        color = if (controller.isRunning) DeckSub else DeckIvory,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(if (controller.isRunning) DeckWell else DeckIvory)
                        .clickable(enabled = !controller.isRunning) { controller.startLocalImport() }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "本地包导入",
                        color = if (controller.isRunning) DeckSub else DeckBg,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // 6-Channel Automated Sequencer LEDs
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DeckModule)
                .border(1.dp, DeckBorder)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "AUTO SEQUENCE // 6-STAGE",
                    color = DeckSub,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                )
                if (controller.isCompleted) {
                    Text(
                        text = "RESET / REPLAY",
                        color = DeckOrange,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { controller.resetToIdle() },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                pipelineSteps.forEach { (st, tag) ->
                    val done = controller.stage.index > st.index
                    val active = controller.stage == st
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(DeckWell)
                            .border(
                                1.dp,
                                when {
                                    done -> DeckMint
                                    active -> DeckOrange
                                    else -> DeckBorder
                                },
                            )
                            .padding(vertical = 7.dp, horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(3.dp)
                                .background(
                                    when {
                                        done -> DeckMint
                                        active -> DeckOrange.copy(alpha = ledBlink)
                                        else -> DeckBorder
                                    },
                                ),
                        )
                        Text(
                            text = tag.substringAfter(' '),
                            color = if (done || active) DeckIvory else DeckSub,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
            }

            // Compact Log Strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DeckWell)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                controller.logs.takeLast(5).forEach { line ->
                    Text(
                        text = line,
                        color = DeckSub,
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
private fun DeckTelemetryTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(DeckModule)
            .border(1.dp, DeckBorder)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = DeckSub,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
