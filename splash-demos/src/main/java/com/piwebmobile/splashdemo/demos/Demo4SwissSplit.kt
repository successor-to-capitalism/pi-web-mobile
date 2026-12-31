/**
 * Demo 4 — Swiss Split (纯白锐利快门 · 极简遮罩切入)
 *
 * Pure #FFFFFF Swiss kinetic typography & razor-sharp shutter reveal:
 * a single central hairline stretches across the screen and parts cleanly like a camera shutter,
 * revealing the crisp π emblem above and PI-WEB wordmark below from zero-gap rectangular clips,
 * paired with a full-width top/bottom 2dp accent edge bar.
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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Demo4SwissSplit() {
    val bg = Color(0xFFFFFFFF)
    val ink = Color(0xFF1A1A1A)
    val muted = Color(0xFF6B7280)
    val hairline = Color(0xFFE5E7EB)
    val accent = Color(0xFF245BCE)

    val horizonDraw = remember { Animatable(0f) }
    val upperReveal = remember { Animatable(0f) }
    val lowerReveal = remember { Animatable(0f) }
    val accentExpand = remember { Animatable(0f) }
    val edgeProgress = remember { Animatable(0f) }
    var stage by remember { mutableIntStateOf(0) }

    val stages = remember {
        listOf(
            "MOUNTING CONTAINER",
            "LAUNCHING SERVER",
            "INJECTING SESSION",
            "READY",
        )
    }

    LaunchedEffect(Unit) {
        val swissEase = CubicBezierEasing(0.19f, 1f, 0.22f, 1f)
        launch {
            horizonDraw.animateTo(1f, tween(620, easing = swissEase))
        }
        launch {
            delay(360)
            upperReveal.animateTo(1f, tween(780, easing = swissEase))
        }
        launch {
            delay(460)
            lowerReveal.animateTo(1f, tween(780, easing = swissEase))
        }
        launch {
            delay(760)
            accentExpand.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        }
        launch {
            delay(280)
            edgeProgress.animateTo(0.34f, tween(820, easing = FastOutSlowInEasing))
            stage = 1
            edgeProgress.animateTo(0.68f, tween(980, easing = FastOutSlowInEasing))
            stage = 2
            edgeProgress.animateTo(0.93f, tween(860, easing = FastOutSlowInEasing))
            stage = 3
            edgeProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
    }

    val infinite = rememberInfiniteTransition(label = "splitBreath")
    val readyDot by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "readyDot",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Center razor-sharp shutter split lockup
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Upper masked slot: π mark rises cleanly out of the center horizon line
            Box(
                modifier = Modifier
                    .height(82.dp)
                    .fillMaxWidth()
                    .clipToBounds(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Canvas(
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .size(66.dp)
                        .graphicsLayer {
                            translationY = 78.dp.toPx() * (1f - upperReveal.value)
                        },
                ) {
                    val w = size.width
                    val h = size.height
                    val sw = 4.8.dp.toPx()
                    val style = Stroke(
                        width = sw,
                        cap = StrokeCap.Square,
                        join = StrokeJoin.Miter,
                    )
                    // Top bar
                    drawLine(
                        color = ink,
                        start = Offset(w * 0.12f, h * 0.22f),
                        end = Offset(w * 0.88f, h * 0.22f),
                        strokeWidth = sw,
                        cap = StrokeCap.Square,
                    )
                    // Left leg
                    val leftPath = Path().apply {
                        moveTo(w * 0.33f, h * 0.22f)
                        lineTo(w * 0.33f, h * 0.70f)
                        quadraticTo(w * 0.33f, h * 0.83f, w * 0.20f, h * 0.85f)
                    }
                    drawPath(leftPath, color = ink, style = style)
                    // Right leg
                    val rightPath = Path().apply {
                        moveTo(w * 0.67f, h * 0.22f)
                        lineTo(w * 0.67f, h * 0.72f)
                        quadraticTo(w * 0.67f, h * 0.84f, w * 0.82f, h * 0.82f)
                    }
                    drawPath(rightPath, color = ink, style = style)
                }
            }

            // Central horizon divider line with centered blue core accent
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            ) {
                val cx = size.width * 0.5f
                val halfW = size.width * 0.5f * horizonDraw.value
                drawLine(
                    color = hairline,
                    start = Offset(cx - halfW, size.height * 0.5f),
                    end = Offset(cx + halfW, size.height * 0.5f),
                    strokeWidth = 1.dp.toPx(),
                )
                val accentHalf = 22.dp.toPx() * accentExpand.value
                if (accentHalf > 0.5f) {
                    drawRect(
                        color = accent,
                        topLeft = Offset(cx - accentHalf, 0f),
                        size = Size(accentHalf * 2f, size.height),
                    )
                }
            }

            // Lower masked slot: wordmark glides cleanly down from the center horizon line
            Box(
                modifier = Modifier
                    .height(66.dp)
                    .fillMaxWidth()
                    .clipToBounds(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .graphicsLayer {
                            translationY = -58.dp.toPx() * (1f - lowerReveal.value)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "PI-WEB",
                        color = ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 7.sp,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "LOCAL WORKSTATION",
                        color = muted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 2.4.sp,
                    )
                }
            }
        }

        // Bottom edge-to-edge quiet status footer + flush 2dp progress hairline
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(
                                if (stage == 3) accent.copy(alpha = readyDot) else accent,
                            ),
                    )
                    AnimatedContent(
                        targetState = stages[stage],
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
                        label = "splitStage",
                    ) { label ->
                        Text(
                            text = label,
                            color = if (stage == 3) accent else muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                        )
                    }
                }

                Text(
                    text = if (stage == 3) "TAP TO REPLAY" else "${(edgeProgress.value * 100).toInt()}%",
                    color = muted.copy(alpha = 0.6f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                )
            }

            // Edge-to-edge flush bottom hairline progress
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            ) {
                drawRect(color = hairline, size = size)
                drawRect(
                    color = accent,
                    size = Size(size.width * edgeProgress.value, size.height),
                )
            }
        }
    }
}
