/**
 * Demo 3 — Swiss Compass (精密规尺构图 · 瑞士制图美学)
 *
 * Pure #FFFFFF canvas with delicate compass-and-straightedge geometric construction circles and
 * tangent hairlines that draw themselves in sync with the π glyph, then fade softly back to an
 * ultra-clean emblem; bottom features a minimalist Swiss vernier ruler with a gliding #245BCE
 * index needle.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Demo3SwissCompass() {
    val bg = Color(0xFFFFFFFF)
    val ink = Color(0xFF1A1A1A)
    val muted = Color(0xFF6B7280)
    val hairline = Color(0xFFE5E8EE)
    val accent = Color(0xFF245BCE)

    val arcSweep = remember { Animatable(0f) }
    val constructionFade = remember { Animatable(1f) }
    val glyphStroke = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val vernierProgress = remember { Animatable(0f) }
    var phase by remember { mutableIntStateOf(0) }

    val phases = remember {
        listOf(
            "CALIBRATING RUNTIME",
            "WARMING ENGINE",
            "VERIFYING SESSION",
            "READY",
        )
    }

    LaunchedEffect(Unit) {
        launch {
            arcSweep.animateTo(1f, tween(950, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
            delay(1300)
            constructionFade.animateTo(0.32f, tween(900, easing = FastOutSlowInEasing))
        }
        launch {
            delay(260)
            glyphStroke.animateTo(1f, tween(1050, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
        }
        launch {
            delay(760)
            titleAlpha.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
        }
        launch {
            delay(320)
            vernierProgress.animateTo(0.35f, tween(850, easing = FastOutSlowInEasing))
            phase = 1
            vernierProgress.animateTo(0.70f, tween(1050, easing = FastOutSlowInEasing))
            phase = 2
            vernierProgress.animateTo(0.94f, tween(880, easing = FastOutSlowInEasing))
            phase = 3
            vernierProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
    }

    val infinite = rememberInfiniteTransition(label = "compassIdle")
    val orbitMicro by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbitMicro",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Precision drafting-compass construction circles & tangent lines
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sweep = arcSweep.value
            val fade = constructionFade.value
            val cx = size.width * 0.5f
            val cy = size.height * 0.43f
            val rOuter = 74.dp.toPx()
            val rInner = 46.dp.toPx()
            val lineW = 1.dp.toPx()

            if (sweep > 0f) {
                drawArc(
                    color = hairline.copy(alpha = fade),
                    startAngle = -90f,
                    sweepAngle = 360f * sweep,
                    useCenter = false,
                    topLeft = Offset(cx - rOuter, cy - rOuter),
                    size = Size(rOuter * 2f, rOuter * 2f),
                    style = Stroke(width = lineW),
                )
                drawArc(
                    color = hairline.copy(alpha = fade * 0.85f),
                    startAngle = 90f,
                    sweepAngle = -360f * sweep,
                    useCenter = false,
                    topLeft = Offset(cx - rInner, cy - rInner),
                    size = Size(rInner * 2f, rInner * 2f),
                    style = Stroke(width = lineW),
                )

                val tickLen = 6.dp.toPx() * sweep
                listOf(
                    Offset(cx, cy - rOuter) to Offset(cx, cy - rOuter - tickLen),
                    Offset(cx, cy + rOuter) to Offset(cx, cy + rOuter + tickLen),
                    Offset(cx - rOuter, cy) to Offset(cx - rOuter - tickLen, cy),
                    Offset(cx + rOuter, cy) to Offset(cx + rOuter + tickLen, cy),
                ).forEach { (a, b) ->
                    drawLine(
                        color = muted.copy(alpha = 0.35f * fade),
                        start = a,
                        end = b,
                        strokeWidth = lineW,
                    )
                }

                val angle = -PI.toFloat() / 2f + orbitMicro
                val dotCenter = Offset(
                    cx + cos(angle) * rOuter,
                    cy + sin(angle) * rOuter,
                )
                val dotSide = 4.dp.toPx()
                drawRect(
                    color = accent.copy(alpha = 0.85f * sweep),
                    topLeft = Offset(dotCenter.x - dotSide * 0.5f, dotCenter.y - dotSide * 0.5f),
                    size = Size(dotSide, dotSide),
                )
            }
        }

        // Center π emblem + clean lockup
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(modifier = Modifier.size(74.dp)) {
                val p = glyphStroke.value
                val w = size.width
                val h = size.height
                val strokeW = 4.6.dp.toPx()
                val style = Stroke(
                    width = strokeW,
                    cap = StrokeCap.Square,
                    join = StrokeJoin.Miter,
                )

                val barT = (p / 0.38f).coerceIn(0f, 1f)
                if (barT > 0f) {
                    val x0 = w * 0.14f
                    val x1 = w * 0.86f
                    drawLine(
                        color = ink,
                        start = Offset(x0, h * 0.24f),
                        end = Offset(x0 + (x1 - x0) * barT, h * 0.24f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Square,
                    )
                }

                val leftT = ((p - 0.28f) / 0.44f).coerceIn(0f, 1f)
                if (leftT > 0f) {
                    val path = Path().apply {
                        moveTo(w * 0.34f, h * 0.24f)
                        lineTo(w * 0.34f, h * 0.70f)
                        quadraticTo(w * 0.34f, h * 0.83f, w * 0.22f, h * 0.84f)
                    }
                    val pm = PathMeasure()
                    pm.setPath(path, false)
                    val dst = Path()
                    pm.getSegment(0f, pm.length * leftT, dst, true)
                    drawPath(dst, color = ink, style = style)
                }

                val rightT = ((p - 0.48f) / 0.52f).coerceIn(0f, 1f)
                if (rightT > 0f) {
                    val path = Path().apply {
                        moveTo(w * 0.66f, h * 0.24f)
                        lineTo(w * 0.66f, h * 0.72f)
                        quadraticTo(w * 0.66f, h * 0.84f, w * 0.80f, h * 0.82f)
                    }
                    val pm = PathMeasure()
                    pm.setPath(path, false)
                    val dst = Path()
                    pm.getSegment(0f, pm.length * rightT, dst, true)
                    drawPath(dst, color = ink, style = style)
                }
            }

            Spacer(modifier = Modifier.height(64.dp))

            Text(
                text = "PI-WEB",
                color = ink.copy(alpha = titleAlpha.value),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 6.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "3.14159 · LOCAL",
                color = muted.copy(alpha = titleAlpha.value * 0.8f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 2.sp,
            )
        }

        // Bottom Swiss vernier precision ruler
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 36.dp, vertical = 34.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = phases[phase],
                transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                label = "compassPhase",
            ) { label ->
                Text(
                    text = label,
                    color = if (phase == 3) accent else muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.8.sp,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Canvas(
                modifier = Modifier
                    .width(200.dp)
                    .height(14.dp),
            ) {
                val ticks = 20
                val baselineY = size.height
                val progress = vernierProgress.value

                drawLine(
                    color = hairline,
                    start = Offset(0f, baselineY),
                    end = Offset(size.width, baselineY),
                    strokeWidth = 1.dp.toPx(),
                )

                for (i in 0..ticks) {
                    val frac = i.toFloat() / ticks.toFloat()
                    val x = size.width * frac
                    val isMajor = i % 5 == 0
                    val tickH = if (isMajor) 8.dp.toPx() else 4.dp.toPx()
                    val passed = frac <= progress
                    drawLine(
                        color = if (passed) ink.copy(alpha = 0.65f) else hairline,
                        start = Offset(x, baselineY),
                        end = Offset(x, baselineY - tickH),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val needleX = size.width * progress
                drawLine(
                    color = accent,
                    start = Offset(needleX, baselineY + 1.dp.toPx()),
                    end = Offset(needleX, 0f),
                    strokeWidth = 2.dp.toPx(),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (phase == 3) "TAP TO REPLAY" else "${(vernierProgress.value * 100).toInt()}%",
                color = muted.copy(alpha = 0.55f),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 1.6.sp,
            )
        }
    }
}
