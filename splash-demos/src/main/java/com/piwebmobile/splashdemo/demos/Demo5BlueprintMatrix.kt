/**
 * Demo 5 — Blueprint Matrix (精密蓝图粒子汇聚 · 稍花哨工程科技感)
 *
 * Deep Slate blueprint canvas (#0F141E) with crisp cyan-ice (#8CCFE0) accents:
 * a clean technical dot grid and vertical scan sweep, while structured micro-square particles
 * converge smoothly from an expanded constellation into an exact pixel-matrix `π` emblem,
 * triggering a clean sharp pulse ripple and telemetry footer.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

private data class MatrixParticle(
    val gx: Int,
    val gy: Int,
    val startOffsetX: Float,
    val startOffsetY: Float,
    val stagger: Float,
    val isAccent: Boolean,
)

private fun buildPiMatrixParticles(): List<MatrixParticle> {
    // 11x10 crisp architectural π glyph mask
    val mask = listOf(
        "###########",
        "###########",
        "..##...##..",
        "..##...##..",
        "..##...##..",
        "..##...##..",
        "..##...##..",
        "..##...##..",
        ".##....###.",
        "##......###",
    )
    val result = mutableListOf<MatrixParticle>()
    var idx = 0
    for (y in mask.indices) {
        val row = mask[y]
        for (x in row.indices) {
            if (row[x] == '#') {
                // Deterministic pseudo-constellation origin around the center
                val angle = (idx * 2.3999632f) // golden angle radians
                val radius = 120f + ((idx * 37) % 130)
                val sx = cos(angle) * radius
                val sy = sin(angle) * radius
                val stagger = ((idx % 12) / 12f) * 0.28f
                val isAccent = (y >= 8 && x >= 7) || (y == 0 && x == 10)
                result.add(
                    MatrixParticle(
                        gx = x,
                        gy = y,
                        startOffsetX = sx,
                        startOffsetY = sy,
                        stagger = stagger,
                        isAccent = isAccent,
                    ),
                )
                idx++
            }
        }
    }
    return result
}

@Composable
fun Demo5BlueprintMatrix() {
    val bg = Color(0xFF0F141E)
    val gridDot = Color(0xFF233044)
    val cyan = Color(0xFF8CCFE0)
    val iceWhite = Color(0xFFE3E8F2)
    val muted = Color(0xFF7D8DA6)

    val particles = remember { buildPiMatrixParticles() }
    val converge = remember { Animatable(0f) }
    val lockPulse = remember { Animatable(0f) }
    val labelAlpha = remember { Animatable(0f) }
    val bottomSweep = remember { Animatable(0f) }
    var settled by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        launch {
            delay(160)
            converge.animateTo(
                1f,
                tween(1550, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
            )
            settled = true
            lockPulse.animateTo(1f, tween(750, easing = FastOutSlowInEasing))
        }
        launch {
            delay(1050)
            labelAlpha.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
        }
        launch {
            delay(200)
            bottomSweep.animateTo(0.45f, tween(950, easing = FastOutSlowInEasing))
            bottomSweep.animateTo(0.84f, tween(950, easing = FastOutSlowInEasing))
            bottomSweep.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
        }
    }

    val infinite = rememberInfiniteTransition(label = "matrixLoop")
    val scanLineY by infinite.animateFloat(
        initialValue = -0.15f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(3400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scanLine",
    )
    val idleWave by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "idleWave",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. Subtle engineering dot grid
            val step = 28.dp.toPx()
            val dotSize = 1.4.dp.toPx()
            var gx = step * 0.5f
            while (gx < size.width) {
                var gy = step * 0.5f
                while (gy < size.height) {
                    drawRect(
                        color = gridDot,
                        topLeft = Offset(gx, gy),
                        size = Size(dotSize, dotSize),
                    )
                    gy += step
                }
                gx += step
            }

            // 2. Soft horizontal radar scanline
            val scanY = size.height * scanLineY
            val bandH = 90.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        cyan.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    startY = scanY - bandH * 0.5f,
                    endY = scanY + bandH * 0.5f,
                ),
                topLeft = Offset(0f, scanY - bandH * 0.5f),
                size = Size(size.width, bandH),
            )

            // 3. Converging pixel-matrix π emblem
            val cx = size.width * 0.5f
            val cy = size.height * 0.43f
            val cell = 9.dp.toPx()
            val gap = 2.dp.toPx()
            val pitch = cell + gap
            val originX = cx - (11 * pitch - gap) * 0.5f
            val originY = cy - (10 * pitch - gap) * 0.5f

            val rawT = converge.value
            val densityScale = 1.dp.toPx()

            particles.forEach { pt ->
                val localT = ((rawT - pt.stagger) / (1f - pt.stagger)).coerceIn(0f, 1f)
                val eased = 1f - (1f - localT) * (1f - localT) * (1f - localT)
                val targetX = originX + pt.gx * pitch
                val targetY = originY + pt.gy * pitch
                val x = targetX + pt.startOffsetX * densityScale * (1f - eased)
                val y = targetY + pt.startOffsetY * densityScale * (1f - eased)

                val waveShimmer = if (settled) {
                    0.82f + 0.18f * sin(idleWave + pt.gx * 0.42f + pt.gy * 0.25f)
                } else {
                    0.35f + 0.65f * eased
                }

                val color = if (pt.isAccent) {
                    cyan.copy(alpha = waveShimmer.coerceIn(0f, 1f))
                } else {
                    iceWhite.copy(alpha = waveShimmer.coerceIn(0f, 1f))
                }

                drawRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(cell, cell),
                )
            }

            // 4. Crisp square lock-on pulse frame after convergence
            val p = lockPulse.value
            if (p > 0.01f && p < 0.99f) {
                val baseHalf = 64.dp.toPx()
                val expand = baseHalf + 44.dp.toPx() * p
                drawRect(
                    color = cyan.copy(alpha = (1f - p) * 0.55f),
                    topLeft = Offset(cx - expand, cy - expand),
                    size = Size(expand * 2f, expand * 2f),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }

        // Center-lower typography lockup
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 185.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "PI-WEB",
                color = iceWhite.copy(alpha = labelAlpha.value),
                fontFamily = FontFamily.Monospace,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 6.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "ARM64 · PROOT · 127.0.0.1:30141",
                color = cyan.copy(alpha = labelAlpha.value * 0.78f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
            )
        }

        // Bottom edge-to-edge precision telemetry bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (settled) "STATUS // ONLINE" else "STATUS // CONVERGING",
                    color = if (settled) cyan else muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                )
                Text(
                    text = if (settled) "TAP TO REPLAY" else "${(bottomSweep.value * 100).toInt()}%",
                    color = muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }

            // Full-width bottom edge progress line
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
            ) {
                drawRect(color = gridDot, size = size)
                drawRect(
                    color = cyan,
                    size = Size(size.width * bottomSweep.value, size.height),
                )
            }
        }
    }
}
