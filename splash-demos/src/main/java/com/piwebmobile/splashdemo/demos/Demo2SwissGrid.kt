/**
 * Demo 2 — Swiss Grid (瑞士海报网格 · 非对称左对齐)
 *
 * Pure #FFFFFF Swiss editorial layout with a razor-thin vertical margin rule on the left,
 * precision architectural coordinate index, clean geometric π constructed from gliding hairline
 * segments, and a quiet 4-phase vertical ledger with an active #245BCE hairline bar.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Demo2SwissGrid() {
    val bg = Color(0xFFFFFFFF)
    val ink = Color(0xFF1A1A1A)
    val muted = Color(0xFF6B7280)
    val faint = Color(0xFFB4BAC5)
    val hairline = Color(0xFFEAECEF)
    val accent = Color(0xFF245BCE)

    val ruleDraw = remember { Animatable(0f) }
    val glyphDraw = remember { Animatable(0f) }
    val textReveal = remember { Animatable(0f) }
    val totalProgress = remember { Animatable(0f) }
    var activeStage by remember { mutableIntStateOf(0) }

    val stages = remember {
        listOf(
            "01" to "PROOT RUNTIME",
            "02" to "NODE 22 CACHE",
            "03" to "LOOPBACK AUTH",
            "04" to "WORKSPACE READY",
        )
    }

    LaunchedEffect(Unit) {
        launch {
            ruleDraw.animateTo(1f, tween(850, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
        }
        launch {
            delay(200)
            glyphDraw.animateTo(1f, tween(950, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
        }
        launch {
            delay(560)
            textReveal.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        }
        launch {
            delay(320)
            totalProgress.animateTo(0.30f, tween(780, easing = FastOutSlowInEasing))
            activeStage = 1
            totalProgress.animateTo(0.64f, tween(920, easing = FastOutSlowInEasing))
            activeStage = 2
            totalProgress.animateTo(0.90f, tween(820, easing = FastOutSlowInEasing))
            activeStage = 3
            totalProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
    }

    val infinite = rememberInfiniteTransition(label = "gridPulse")
    val dotPulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotPulse",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Architectural vertical index rail + top/bottom margin hairlines
        Canvas(modifier = Modifier.fillMaxSize()) {
            val t = ruleDraw.value
            val railX = 28.dp.toPx()
            val strokePx = 1.dp.toPx()

            // Vertical spine line growing top -> bottom
            drawLine(
                color = hairline,
                start = Offset(railX, 0f),
                end = Offset(railX, size.height * t),
                strokeWidth = strokePx,
            )

            // Subtle accent segment riding down the vertical spine according to boot progress
            val accentSegH = 32.dp.toPx()
            val accentTop = (size.height * 0.14f) + (size.height * 0.62f) * totalProgress.value
            drawRect(
                color = accent,
                topLeft = Offset(railX - 1.dp.toPx(), accentTop),
                size = Size(2.dp.toPx(), accentSegH),
            )

            // Fine horizontal baseline dividing hero & ledger
            val splitY = size.height * 0.62f
            drawLine(
                color = hairline,
                start = Offset(railX, splitY),
                end = Offset(railX + (size.width - railX) * t, splitY),
                strokeWidth = strokePx,
            )
        }

        // Top editorial index header
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(start = 48.dp, end = 28.dp, top = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "ARM64 // LOCAL",
                color = muted.copy(alpha = textReveal.value * 0.8f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.8.sp,
            )
            Text(
                text = "127.0.0.1:30141",
                color = faint.copy(alpha = textReveal.value),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.sp,
            )
        }

        // Upper-middle Swiss asymmetric hero lockup
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 48.dp, end = 28.dp, bottom = 110.dp),
        ) {
            // Precision architectural π mark built from sharp rectilinear bars
            Canvas(modifier = Modifier.size(width = 64.dp, height = 60.dp)) {
                val p = glyphDraw.value
                val w = size.width
                val h = size.height
                val sw = 4.5.dp.toPx()

                // Horizontal top beam
                val barT = (p / 0.38f).coerceIn(0f, 1f)
                if (barT > 0f) {
                    drawLine(
                        color = ink,
                        start = Offset(0f, h * 0.16f),
                        end = Offset(w * 0.92f * barT, h * 0.16f),
                        strokeWidth = sw,
                        cap = StrokeCap.Square,
                    )
                }

                // Left pillar
                val leftT = ((p - 0.25f) / 0.42f).coerceIn(0f, 1f)
                if (leftT > 0f) {
                    val x = w * 0.24f
                    val y0 = h * 0.16f
                    val y1 = h * 0.86f
                    drawLine(
                        color = ink,
                        start = Offset(x, y0),
                        end = Offset(x, y0 + (y1 - y0) * leftT),
                        strokeWidth = sw,
                        cap = StrokeCap.Square,
                    )
                }

                // Right pillar
                val rightT = ((p - 0.42f) / 0.45f).coerceIn(0f, 1f)
                if (rightT > 0f) {
                    val x = w * 0.66f
                    val y0 = h * 0.16f
                    val y1 = h * 0.86f
                    drawLine(
                        color = ink,
                        start = Offset(x, y0),
                        end = Offset(x, y0 + (y1 - y0) * rightT),
                        strokeWidth = sw,
                        cap = StrokeCap.Square,
                    )
                }

                // Crisp Swiss blue foot accent bar
                val footT = ((p - 0.72f) / 0.28f).coerceIn(0f, 1f)
                if (footT > 0f) {
                    drawLine(
                        color = accent,
                        start = Offset(w * 0.66f, h * 0.86f),
                        end = Offset(w * 0.66f + w * 0.24f * footT, h * 0.86f),
                        strokeWidth = sw,
                        cap = StrokeCap.Square,
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = textReveal.value
                    translationY = 10.dp.toPx() * (1f - textReveal.value)
                },
            ) {
                Text(
                    text = "PI-WEB",
                    color = ink,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 5.sp,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "PRIVATE CODING WORKSTATION",
                    color = muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp,
                )
            }
        }

        // Lower Swiss editorial boot ledger
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(start = 48.dp, end = 28.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            stages.forEachIndexed { idx, (code, label) ->
                val isCurrent = idx == activeStage
                val isDone = idx < activeStage || (idx == 3 && activeStage == 3)
                val rowAlpha by animateFloatAsState(
                    targetValue = when {
                        isCurrent -> 1f
                        isDone -> 0.55f
                        else -> 0.22f
                    },
                    animationSpec = tween(260),
                    label = "ledgerRow$idx",
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .background(
                                when {
                                    isCurrent && activeStage == 3 -> accent.copy(alpha = dotPulse)
                                    isCurrent -> accent
                                    isDone -> ink.copy(alpha = 0.45f)
                                    else -> hairline
                                },
                            ),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = code,
                        color = (if (isCurrent) accent else muted).copy(alpha = rowAlpha),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = label,
                        color = (if (isCurrent) ink else muted).copy(alpha = rowAlpha),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        letterSpacing = 1.4.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${(totalProgress.value * 100).toInt()}%",
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (activeStage == 3) "TAP TO REPLAY" else "",
                    color = muted.copy(alpha = 0.45f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    letterSpacing = 1.5.sp,
                )
            }
        }
    }
}
