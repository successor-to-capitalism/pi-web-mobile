/**
 * Demo 4 — Pine Aurora (松夜微光流体 · 稍花哨氛围感)
 *
 * Deep Pine canvas (#131A19) with slow-drifting harmonic aurora light fields, concentric
 * precision orbital rings with orbiting light beads, and a luminous π mark swept by a traveling
 * highlight shimmer.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Brush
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
fun Demo4PineAurora() {
    val bg = Color(0xFF131A19)
    val textPrimary = Color(0xFFE6EDE8)
    val textMuted = Color(0xFF9BB2A4)
    val sageAccent = Color(0xFFACCCB7)
    val emeraldGlow = Color(0xFF2B7A66)
    val cyanGlow = Color(0xFF3E8E9E)
    val warmHighlight = Color(0xFFE6F4EA)

    val emblemReveal = remember { Animatable(0f) }
    val ringExpand = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    var phaseIdx by remember { mutableIntStateOf(0) }

    val phases = remember {
        listOf(
            "Waking Linux container",
            "Warming Pi-Web engine",
            "Securing loopback channel",
            "Workspace ready",
        )
    }

    LaunchedEffect(Unit) {
        launch {
            ringExpand.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        }
        launch {
            delay(200)
            emblemReveal.animateTo(1f, tween(1150, easing = FastOutSlowInEasing))
        }
        launch {
            delay(650)
            textAlpha.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
        launch {
            delay(950)
            phaseIdx = 1
            delay(1000)
            phaseIdx = 2
            delay(950)
            phaseIdx = 3
        }
    }

    val infinite = rememberInfiniteTransition(label = "auroraLoop")
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbitAngle",
    )
    val auraDrift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "auraDrift",
    )
    val shimmer by infinite.animateFloat(
        initialValue = -0.2f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer",
    )
    val breath by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Ambient drifting aurora light fields + precision orbital geometry
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.44f
            val minDim = minOf(size.width, size.height)

            // Aurora blob 1 (emerald sage)
            val b1 = Offset(
                x = cx + cos(auraDrift) * minDim * 0.22f,
                y = cy + sin(auraDrift * 1.2f) * minDim * 0.16f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        emeraldGlow.copy(alpha = 0.34f * ringExpand.value),
                        emeraldGlow.copy(alpha = 0.08f * ringExpand.value),
                        Color.Transparent,
                    ),
                    center = b1,
                    radius = minDim * 0.62f * breath,
                ),
                radius = minDim * 0.62f * breath,
                center = b1,
            )

            // Aurora blob 2 (cool teal)
            val b2 = Offset(
                x = cx - sin(auraDrift * 0.8f) * minDim * 0.24f,
                y = cy - cos(auraDrift) * minDim * 0.18f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        cyanGlow.copy(alpha = 0.24f * ringExpand.value),
                        Color.Transparent,
                    ),
                    center = b2,
                    radius = minDim * 0.52f,
                ),
                radius = minDim * 0.52f,
                center = b2,
            )

            // Concentric orbital hairlines
            val r1 = 68.dp.toPx() * ringExpand.value
            val r2 = 104.dp.toPx() * ringExpand.value
            if (r1 > 4f) {
                drawCircle(
                    color = sageAccent.copy(alpha = 0.22f),
                    radius = r1,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawCircle(
                    color = sageAccent.copy(alpha = 0.11f),
                    radius = r2,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Orbiting luminous beads on inner & outer rings
                val bead1 = Offset(
                    cx + cos(orbitAngle) * r1,
                    cy + sin(orbitAngle) * r1,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(warmHighlight.copy(alpha = 0.9f), Color.Transparent),
                        center = bead1,
                        radius = 12.dp.toPx(),
                    ),
                    radius = 12.dp.toPx(),
                    center = bead1,
                )
                drawCircle(
                    color = warmHighlight,
                    radius = 2.4.dp.toPx(),
                    center = bead1,
                )

                val bead2Angle = -orbitAngle * 0.65f + 1.8f
                val bead2 = Offset(
                    cx + cos(bead2Angle) * r2,
                    cy + sin(bead2Angle) * r2,
                )
                drawCircle(
                    color = sageAccent.copy(alpha = 0.7f),
                    radius = 2.dp.toPx(),
                    center = bead2,
                )
            }
        }

        // Center shimmering π glyph + typography
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 52.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(modifier = Modifier.size(82.dp)) {
                val p = emblemReveal.value
                val w = size.width
                val h = size.height
                val strokeW = 4.6.dp.toPx()

                val shimmerBrush = Brush.linearGradient(
                    colors = listOf(
                        sageAccent,
                        warmHighlight,
                        sageAccent,
                    ),
                    start = Offset(w * (shimmer - 0.35f), 0f),
                    end = Offset(w * (shimmer + 0.35f), h),
                )

                val style = Stroke(
                    width = strokeW,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )

                val fullPath = Path().apply {
                    moveTo(w * 0.14f, h * 0.25f)
                    lineTo(w * 0.86f, h * 0.25f)
                }
                val legLeft = Path().apply {
                    moveTo(w * 0.34f, h * 0.25f)
                    lineTo(w * 0.34f, h * 0.68f)
                    quadraticTo(w * 0.34f, h * 0.83f, w * 0.21f, h * 0.84f)
                }
                val legRight = Path().apply {
                    moveTo(w * 0.66f, h * 0.25f)
                    lineTo(w * 0.66f, h * 0.72f)
                    quadraticTo(w * 0.66f, h * 0.84f, w * 0.80f, h * 0.82f)
                }

                listOf(
                    fullPath to (p / 0.45f).coerceIn(0f, 1f),
                    legLeft to ((p - 0.25f) / 0.50f).coerceIn(0f, 1f),
                    legRight to ((p - 0.45f) / 0.55f).coerceIn(0f, 1f),
                ).forEach { (src, frac) ->
                    if (frac > 0f) {
                        val pm = PathMeasure()
                        pm.setPath(src, false)
                        val dst = Path()
                        pm.getSegment(0f, pm.length * frac, dst, true)
                        drawPath(dst, brush = shimmerBrush, style = style)
                    }
                }
            }

            Spacer(modifier = Modifier.height(54.dp))

            Text(
                text = "Pi-Web",
                color = textPrimary.copy(alpha = textAlpha.value),
                fontSize = 22.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = 5.sp,
            )
        }

        // Bottom subtle glassless status strip
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 38.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .background(Color(0xFF1F2B28).copy(alpha = 0.82f))
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                AnimatedContent(
                    targetState = phases[phaseIdx],
                    transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(220)) },
                    label = "auroraPhase",
                ) { text ->
                    Text(
                        text = text,
                        color = if (phaseIdx == 3) warmHighlight else sageAccent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.8.sp,
                    )
                }
            }

            Text(
                text = if (phaseIdx == 3) "TAP TO REPLAY" else "",
                color = textMuted.copy(alpha = 0.45f),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.6.sp,
            )
        }
    }
}
