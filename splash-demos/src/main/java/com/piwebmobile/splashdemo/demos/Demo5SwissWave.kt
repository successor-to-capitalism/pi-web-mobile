/**
 * Demo 5 — Swiss Wave (极简精密声波 · 纯白微动效)
 *
 * Pure #FFFFFF Swiss modernist canvas with a slightly richer yet restrained mechanical-precision
 * animation: a double-hairline architectural echo draws the π emblem, while a horizontal array of
 * fine vertical Swiss instrument ticks ripples smoothly like a damped harmonic wave during boot
 * and settles into a razor-flat resting hairline when ready.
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
import androidx.compose.ui.geometry.Size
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Demo5SwissWave() {
    val bg = Color(0xFFFFFFFF)
    val ink = Color(0xFF1A1A1A)
    val muted = Color(0xFF6B7280)
    val hairline = Color(0xFFE5E8EE)
    val accent = Color(0xFF245BCE)

    val echoProgress = remember { Animatable(0f) }
    val mainProgress = remember { Animatable(0f) }
    val wordAlpha = remember { Animatable(0f) }
    val waveEnvelope = remember { Animatable(0f) }
    val bootProgress = remember { Animatable(0f) }
    var stageIndex by remember { mutableIntStateOf(0) }

    val stages = remember {
        listOf(
            "INITIALIZING PROOT",
            "WARMING NODE 22",
            "CONNECTING LOOPBACK",
            "READY",
        )
    }

    LaunchedEffect(Unit) {
        val swissEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
        launch {
            echoProgress.animateTo(1f, tween(900, easing = swissEase))
        }
        launch {
            delay(180)
            mainProgress.animateTo(1f, tween(1050, easing = swissEase))
        }
        launch {
            delay(650)
            wordAlpha.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        }
        launch {
            delay(200)
            waveEnvelope.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        }
        launch {
            delay(300)
            bootProgress.animateTo(0.32f, tween(850, easing = FastOutSlowInEasing))
            stageIndex = 1
            bootProgress.animateTo(0.68f, tween(1050, easing = FastOutSlowInEasing))
            stageIndex = 2
            bootProgress.animateTo(0.94f, tween(900, easing = FastOutSlowInEasing))
            stageIndex = 3
            bootProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
            // Smoothly damp wave into quiet idle breathing once READY
            waveEnvelope.animateTo(0.18f, tween(800, easing = FastOutSlowInEasing))
        }
    }

    val infinite = rememberInfiniteTransition(label = "waveLoop")
    val phaseRad by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phaseRad",
    )
    val squareBreath by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "squareBreath",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Center emblem with faint architectural offset echo + wordmark
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(modifier = Modifier.size(86.dp)) {
                val w = size.width
                val h = size.height
                val mainStyle = Stroke(
                    width = 4.8.dp.toPx(),
                    cap = StrokeCap.Square,
                    join = StrokeJoin.Miter,
                )
                val echoStyle = Stroke(
                    width = 1.dp.toPx(),
                    cap = StrokeCap.Square,
                    join = StrokeJoin.Miter,
                )

                fun drawPi(
                    progress: Float,
                    color: Color,
                    style: Stroke,
                    dx: Float,
                    dy: Float,
                ) {
                    val barT = (progress / 0.40f).coerceIn(0f, 1f)
                    if (barT > 0f) {
                        val x0 = w * 0.14f + dx
                        val x1 = w * 0.86f + dx
                        val y = h * 0.24f + dy
                        drawLine(
                            color = color,
                            start = Offset(x0, y),
                            end = Offset(x0 + (x1 - x0) * barT, y),
                            strokeWidth = style.width,
                            cap = StrokeCap.Square,
                        )
                    }
                    val leftT = ((progress - 0.28f) / 0.44f).coerceIn(0f, 1f)
                    if (leftT > 0f) {
                        val p = Path().apply {
                            moveTo(w * 0.34f + dx, h * 0.24f + dy)
                            lineTo(w * 0.34f + dx, h * 0.68f + dy)
                            quadraticTo(w * 0.34f + dx, h * 0.82f + dy, w * 0.22f + dx, h * 0.84f + dy)
                        }
                        val pm = PathMeasure()
                        pm.setPath(p, false)
                        val dst = Path()
                        pm.getSegment(0f, pm.length * leftT, dst, true)
                        drawPath(dst, color = color, style = style)
                    }
                    val rightT = ((progress - 0.46f) / 0.54f).coerceIn(0f, 1f)
                    if (rightT > 0f) {
                        val p = Path().apply {
                            moveTo(w * 0.66f + dx, h * 0.24f + dy)
                            lineTo(w * 0.66f + dx, h * 0.72f + dy)
                            quadraticTo(w * 0.66f + dx, h * 0.84f + dy, w * 0.80f + dx, h * 0.82f + dy)
                        }
                        val pm = PathMeasure()
                        pm.setPath(p, false)
                        val dst = Path()
                        pm.getSegment(0f, pm.length * rightT, dst, true)
                        drawPath(dst, color = color, style = style)
                    }
                }

                // Subtle architectural hairline offset shadow/echo
                val offsetPx = 6.dp.toPx()
                drawPi(
                    progress = echoProgress.value,
                    color = accent.copy(alpha = 0.22f),
                    style = echoStyle,
                    dx = offsetPx,
                    dy = offsetPx,
                )

                // Crisp primary black ink mark
                drawPi(
                    progress = mainProgress.value,
                    color = ink,
                    style = mainStyle,
                    dx = 0f,
                    dy = 0f,
                )

                // Single top-right blue anchor square
                if (mainProgress.value > 0.85f) {
                    val a = ((mainProgress.value - 0.85f) / 0.15f).coerceIn(0f, 1f) *
                        if (stageIndex == 3) squareBreath else 1f
                    val sq = 4.5.dp.toPx()
                    drawRect(
                        color = accent.copy(alpha = a),
                        topLeft = Offset(w * 0.88f, h * 0.08f),
                        size = Size(sq, sq),
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "PI-WEB",
                color = ink.copy(alpha = wordAlpha.value),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 6.5.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "LOCAL WORKSTATION",
                color = muted.copy(alpha = wordAlpha.value * 0.82f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 2.4.sp,
            )
        }

        // Bottom harmonic Swiss instrument wave + stage caption
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 36.dp, vertical = 34.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Precision vertical harmonic tick array
            Canvas(
                modifier = Modifier
                    .width(184.dp)
                    .height(28.dp),
            ) {
                val count = 25
                val midY = size.height * 0.5f
                val maxAmp = size.height * 0.44f
                val barW = 1.6.dp.toPx()
                val stepX = size.width / (count - 1).toFloat()
                val env = waveEnvelope.value
                val prog = bootProgress.value

                for (i in 0 until count) {
                    val norm = i.toFloat() / (count - 1).toFloat()
                    // Bell window so edges stay calm and center ripples cleanly
                    val bell = sin(norm * PI.toFloat())
                    val osc = abs(sin(phaseRad - norm * 5.2f))
                    val halfH = (1.5.dp.toPx() + maxAmp * bell * osc * env)
                        .coerceAtLeast(1.5.dp.toPx())
                    val x = i * stepX
                    val active = norm <= prog
                    val barColor = when {
                        active && i % 4 == 0 -> accent
                        active -> ink.copy(alpha = 0.78f)
                        else -> hairline
                    }
                    drawLine(
                        color = barColor,
                        start = Offset(x, midY - halfH),
                        end = Offset(x, midY + halfH),
                        strokeWidth = barW,
                        cap = StrokeCap.Square,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            AnimatedContent(
                targetState = stages[stageIndex],
                transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                label = "waveStage",
            ) { label ->
                Text(
                    text = label,
                    color = if (stageIndex == 3) accent else muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.8.sp,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (stageIndex == 3) "TAP TO REPLAY" else "",
                color = muted.copy(alpha = 0.45f),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 1.6.sp,
            )
        }
    }
}
