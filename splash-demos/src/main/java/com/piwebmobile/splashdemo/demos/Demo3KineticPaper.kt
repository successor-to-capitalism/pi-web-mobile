/**
 * Demo 3 — Kinetic Paper (暖沙包豪斯动态几何)
 *
 * Uses upstream Pi-Web's warm `sand` palette (#FAF6EE paper, #2E2A22 ink, #7A4F10 amber).
 * Three crisp architectural rectangles glide on spring physics to interlock into the π mark,
 * followed by a golden-ratio hairline reveal, editorial typography, and minimal step indicators.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Demo3KineticPaper() {
    val paper = Color(0xFFFAF6EE)
    val panel = Color(0xFFEBE3D4)
    val ink = Color(0xFF2E2A22)
    val muted = Color(0xFF665B4B)
    val amber = Color(0xFF7A4F10)

    val topBarSlide = remember { Animatable(0f) }
    val leftLegSlide = remember { Animatable(0f) }
    val rightLegSlide = remember { Animatable(0f) }
    val accentStamp = remember { Animatable(0f) }
    val ruleExpand = remember { Animatable(0f) }
    val titleReveal = remember { Animatable(0f) }
    var activeStep by remember { mutableIntStateOf(0) }

    val stepTitles = remember {
        listOf("容器唤醒", "引擎就绪", "安全鉴权", "工作区已就绪")
    }

    LaunchedEffect(Unit) {
        launch {
            delay(120)
            topBarSlide.animateTo(
                1f,
                spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            delay(280)
            leftLegSlide.animateTo(
                1f,
                spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            delay(420)
            rightLegSlide.animateTo(
                1f,
                spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            delay(760)
            accentStamp.animateTo(
                1f,
                spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
            )
        }
        launch {
            delay(880)
            ruleExpand.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
        launch {
            delay(980)
            titleReveal.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        }
        launch {
            delay(600)
            activeStep = 1
            delay(900)
            activeStep = 2
            delay(900)
            activeStep = 3
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(paper),
    ) {
        // Subtle editorial vertical paper band on the right edge
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bandW = size.width * 0.08f
            drawRect(
                color = panel.copy(alpha = 0.55f),
                topLeft = Offset(size.width - bandW, 0f),
                size = Size(bandW, size.height),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            // Bauhaus interlocking geometric π blocks
            Canvas(modifier = Modifier.size(width = 112.dp, height = 96.dp)) {
                val u = size.width / 8f
                val strokeThick = u * 1.15f

                // Top bar glides in from left
                val tTop = topBarSlide.value
                val topOffsetX = -size.width * 0.45f * (1f - tTop)
                drawRect(
                    color = ink.copy(alpha = tTop.coerceIn(0f, 1f)),
                    topLeft = Offset(topOffsetX, u * 0.8f),
                    size = Size(u * 7.2f, strokeThick),
                )

                // Left pillar rises from below
                val tLeft = leftLegSlide.value
                val leftOffsetY = size.height * 0.55f * (1f - tLeft)
                drawRect(
                    color = ink.copy(alpha = tLeft.coerceIn(0f, 1f)),
                    topLeft = Offset(u * 1.5f, u * 1.95f + leftOffsetY),
                    size = Size(strokeThick, u * 4.7f),
                )

                // Right pillar drops from above
                val tRight = rightLegSlide.value
                val rightOffsetY = -size.height * 0.5f * (1f - tRight)
                drawRect(
                    color = ink.copy(alpha = tRight.coerceIn(0f, 1f)),
                    topLeft = Offset(u * 4.75f, u * 1.95f + rightOffsetY),
                    size = Size(strokeThick, u * 4.7f),
                )

                // Warm amber geometric foot-cap stamping onto right pillar
                val tAccent = accentStamp.value
                if (tAccent > 0.01f) {
                    val footW = u * 1.3f * tAccent.coerceIn(0f, 1.15f)
                    drawRect(
                        color = amber.copy(alpha = tAccent.coerceIn(0f, 1f)),
                        topLeft = Offset(u * 5.9f, u * 5.5f),
                        size = Size(footW, strokeThick),
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Expanding editorial rule
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp),
            ) {
                drawRect(
                    color = ink.copy(alpha = 0.22f),
                    topLeft = Offset.Zero,
                    size = Size(size.width * ruleExpand.value, size.height),
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = titleReveal.value
                    translationY = 14.dp.toPx() * (1f - titleReveal.value)
                },
            ) {
                Text(
                    text = "Pi-Web Mobile",
                    color = ink,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.5).sp,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "ARM64 Local Coding Environment",
                    color = muted,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.6.sp,
                )
            }
        }

        // Bottom 4-step tactile progress bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 34.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 0..3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .background(
                                when {
                                    i < activeStep -> ink
                                    i == activeStep -> amber
                                    else -> panel
                                },
                            ),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stepTitles[activeStep],
                    color = if (activeStep == 3) amber else muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (activeStep == 3) "轻点重播" else "0${activeStep + 1} / 04",
                    color = muted.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
