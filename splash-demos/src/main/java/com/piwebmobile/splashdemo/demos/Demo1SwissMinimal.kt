/**
 * Demo 1 — Swiss Minimal (极简瑞士现代白)
 *
 * Pure #FFFFFF canvas with architectural crosshair guides, precision stroke-drawn `π` emblem,
 * restrained letter-spacing reveal, razor-thin accent progress sweep, and quiet phase captions.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Demo1SwissMinimal() {
    val bg = Color(0xFFFFFFFF)
    val ink = Color(0xFF1A1A1A)
    val muted = Color(0xFF6B7280)
    val hairline = Color(0xFFEAECEF)
    val accent = Color(0xFF245BCE)

    val guideReveal = remember { Animatable(0f) }
    val strokeProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val bootProgress = remember { Animatable(0f) }
    var stageIndex by remember { mutableIntStateOf(0) }

    val stages = remember {
        listOf(
            "INITIALIZING PROOT",
            "STARTING NODE 22",
            "MOUNTING WORKSPACE",
            "READY",
        )
    }

    LaunchedEffect(Unit) {
        launch {
            guideReveal.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
            delay(1800)
            guideReveal.animateTo(0.28f, tween(900, easing = FastOutSlowInEasing))
        }
        launch {
            delay(180)
            strokeProgress.animateTo(
                1f,
                tween(1100, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            )
        }
        launch {
            delay(680)
            wordmarkAlpha.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
        }
        launch {
            delay(350)
            bootProgress.animateTo(0.32f, tween(850, easing = FastOutSlowInEasing))
            stageIndex = 1
            bootProgress.animateTo(0.68f, tween(1100, easing = FastOutSlowInEasing))
            stageIndex = 2
            bootProgress.animateTo(0.92f, tween(950, easing = FastOutSlowInEasing))
            stageIndex = 3
            bootProgress.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        }
    }

    val infinite = rememberInfiniteTransition(label = "swissBreath")
    val idlePulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "swissDotPulse",
    )
    val shimmerSweep by infinite.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "swissBarSweep",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Ultra-minimal architectural crosshair guide lines
        Canvas(modifier = Modifier.fillMaxSize()) {
            val a = guideReveal.value
            if (a > 0.01f) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.44f
                val halfLen = minOf(size.width, size.height) * 0.42f * a
                val lineColor = hairline.copy(alpha = a)
                drawLine(
                    color = lineColor,
                    start = Offset(cx - halfLen, cy),
                    end = Offset(cx + halfLen, cy),
                    strokeWidth = 1.dp.toPx(),
                )
                drawLine(
                    color = lineColor,
                    start = Offset(cx, cy - halfLen),
                    end = Offset(cx, cy + halfLen),
                    strokeWidth = 1.dp.toPx(),
                )
                // Small corner calibration ticks around emblem frame
                val boxHalf = 54.dp.toPx()
                val tick = 7.dp.toPx() * a
                val corners = listOf(
                    Offset(cx - boxHalf, cy - boxHalf) to Offset(1f, 1f),
                    Offset(cx + boxHalf, cy - boxHalf) to Offset(-1f, 1f),
                    Offset(cx - boxHalf, cy + boxHalf) to Offset(1f, -1f),
                    Offset(cx + boxHalf, cy + boxHalf) to Offset(-1f, -1f),
                )
                corners.forEach { (pt, dir) ->
                    drawLine(
                        color = muted.copy(alpha = 0.25f * a),
                        start = pt,
                        end = Offset(pt.x + tick * dir.x, pt.y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        color = muted.copy(alpha = 0.25f * a),
                        start = pt,
                        end = Offset(pt.x, pt.y + tick * dir.y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }

        // Center mark + typographic lockup
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 52.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(modifier = Modifier.size(84.dp)) {
                val p = strokeProgress.value
                val w = size.width
                val h = size.height
                val strokeWidth = 5.dp.toPx()
                val strokeStyle = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Square,
                    join = StrokeJoin.Miter,
                )

                // Top bar of π (0.0 -> 0.40)
                val barT = (p / 0.40f).coerceIn(0f, 1f)
                if (barT > 0f) {
                    val startX = w * 0.14f
                    val endX = w * 0.86f
                    val y = h * 0.24f
                    drawLine(
                        color = ink,
                        start = Offset(startX, y),
                        end = Offset(startX + (endX - startX) * barT, y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Square,
                    )
                }

                // Left leg of π (0.30 -> 0.72)
                val leftT = ((p - 0.30f) / 0.42f).coerceIn(0f, 1f)
                if (leftT > 0f) {
                    val leftPath = Path().apply {
                        moveTo(w * 0.34f, h * 0.24f)
                        lineTo(w * 0.34f, h * 0.68f)
                        quadraticTo(w * 0.34f, h * 0.82f, w * 0.22f, h * 0.84f)
                    }
                    val pm = PathMeasure()
                    pm.setPath(leftPath, false)
                    val dst = Path()
                    pm.getSegment(0f, pm.length * leftT, dst, true)
                    drawPath(dst, color = ink, style = strokeStyle)
                }

                // Right leg of π (0.48 -> 1.00)
                val rightT = ((p - 0.48f) / 0.52f).coerceIn(0f, 1f)
                if (rightT > 0f) {
                    val rightPath = Path().apply {
                        moveTo(w * 0.66f, h * 0.24f)
                        lineTo(w * 0.66f, h * 0.72f)
                        quadraticTo(w * 0.66f, h * 0.84f, w * 0.80f, h * 0.82f)
                    }
                    val pm = PathMeasure()
                    pm.setPath(rightPath, false)
                    val dst = Path()
                    pm.getSegment(0f, pm.length * rightT, dst, true)
                    drawPath(dst, color = ink, style = strokeStyle)
                }

                // Single blue accent square pixel dot at top-right once mark settles
                if (p > 0.85f) {
                    val dotAlpha = ((p - 0.85f) / 0.15f).coerceIn(0f, 1f) *
                        if (stageIndex == 3) idlePulse else 1f
                    val dotSize = 5.dp.toPx()
                    drawRect(
                        color = accent.copy(alpha = dotAlpha),
                        topLeft = Offset(w * 0.86f - dotSize * 0.5f, h * 0.10f),
                        size = androidx.compose.ui.geometry.Size(dotSize, dotSize),
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            val alpha = wordmarkAlpha.value
            val letterSpacing = (2.5f + 4.5f * alpha).sp
            Text(
                text = "PI-WEB",
                color = ink.copy(alpha = alpha),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = letterSpacing,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "LOCAL WORKSTATION",
                color = muted.copy(alpha = alpha * 0.85f),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.5.sp,
            )
        }

        // Bottom minimal progress bar & stage label
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 36.dp, vertical = 34.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = stages[stageIndex],
                transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                label = "swissStage",
            ) { label ->
                Text(
                    text = label,
                    color = if (stageIndex == 3) accent else muted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.8.sp,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Canvas(
                modifier = Modifier
                    .width(160.dp)
                    .height(2.dp),
            ) {
                val trackH = size.height
                drawRect(color = hairline, size = size)
                val fillW = size.width * bootProgress.value
                drawRect(
                    color = accent,
                    size = androidx.compose.ui.geometry.Size(fillW, trackH),
                )
                if (bootProgress.value < 0.99f && fillW > 8f) {
                    val glintX = (size.width * shimmerSweep).coerceIn(0f, fillW)
                    drawRect(
                        color = Color.White.copy(alpha = 0.65f),
                        topLeft = Offset((glintX - 10.dp.toPx()).coerceAtLeast(0f), 0f),
                        size = androidx.compose.ui.geometry.Size(
                            16.dp.toPx().coerceAtMost(fillW),
                            trackH,
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = if (stageIndex == 3) "TAP TO REPLAY" else "",
                color = muted.copy(alpha = 0.45f),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.6.sp,
            )
        }
    }
}
