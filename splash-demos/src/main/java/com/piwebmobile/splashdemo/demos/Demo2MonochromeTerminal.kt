/**
 * Demo 2 — Monochrome Terminal (纯黑极客终端序列)
 *
 * Crisp developer boot console on #111214 obsidian canvas: geometric π monogram, live elapsed
 * timer, clean line-by-line local engine boot sequence, segmented progress blocks, and blinking
 * block cursor.
 */
package com.piwebmobile.splashdemo.demos

import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class BootLogItem(
    val timestamp: String,
    val tag: String,
    val message: String,
    val ok: Boolean = true,
)

@Composable
fun Demo2MonochromeTerminal() {
    val bg = Color(0xFF111214)
    val fg = Color(0xFFE8EAED)
    val dim = Color(0xFF7B818C)
    val subtle = Color(0xFF23262C)
    val green = Color(0xFF4ADE80)
    val accent = Color(0xFFA4C2F4)

    val bootItems = remember {
        listOf(
            BootLogItem("+0.08s", "rootfs", "debian-bookworm arm64 mounted"),
            BootLogItem("+0.31s", "proot ", "seccomp filter=stacked"),
            BootLogItem("+1.14s", "node  ", "v22.24.0 compile-cache warm"),
            BootLogItem("+2.28s", "next  ", "listening 127.0.0.1:30141"),
            BootLogItem("+2.54s", "auth  ", "httponly session injected"),
            BootLogItem("+2.70s", "ready ", "pi-web workspace online"),
        )
    }

    var visibleLines by remember { mutableIntStateOf(0) }
    var elapsedMs by remember { mutableIntStateOf(0) }
    val progressAnim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            val start = System.currentTimeMillis()
            while (visibleLines < bootItems.size) {
                elapsedMs = (System.currentTimeMillis() - start).toInt()
                delay(33L)
            }
            elapsedMs = 2700
        }
        launch {
            val delays = listOf(220L, 420L, 580L, 640L, 420L, 380L)
            delays.forEachIndexed { idx, wait ->
                delay(wait)
                visibleLines = idx + 1
                progressAnim.animateTo(
                    targetValue = (idx + 1).toFloat() / bootItems.size.toFloat(),
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    val infinite = rememberInfiniteTransition(label = "termBlink")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cursorAlpha",
    )

    val isDone = visibleLines >= bootItems.size

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp),
    ) {
        // Top header bar with crisp geometric π mark and live ms counter
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(if (isDone) green else accent),
                )
                Text(
                    text = "PI-WEB // LOCAL ENGINE",
                    color = fg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp,
                )
            }

            Text(
                text = String.format("%04dms", elapsedMs),
                color = dim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        }

        // Main monochrome terminal center block
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Minimal geometric π glyph in sharp monochrome blocks
            Canvas(modifier = Modifier.size(width = 56.dp, height = 52.dp)) {
                val u = size.width / 7f
                // Top horizontal bar
                drawRect(color = fg, topLeft = Offset(0f, 0f), size = Size(u * 7f, u * 1.05f))
                // Left pillar
                drawRect(color = fg, topLeft = Offset(u * 1.35f, u), size = Size(u * 1.05f, u * 4.5f))
                drawRect(color = fg, topLeft = Offset(u * 0.6f, u * 5.2f), size = Size(u * 1.3f, u * 0.9f))
                // Right pillar
                drawRect(color = fg, topLeft = Offset(u * 4.45f, u), size = Size(u * 1.05f, u * 4.8f))
                drawRect(color = accent, topLeft = Offset(u * 5.5f, u * 4.9f), size = Size(u * 1.1f, u * 0.9f))
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bootItems.take(visibleLines).forEachIndexed { idx, item ->
                    val isLast = idx == bootItems.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.timestamp,
                            color = dim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = item.tag,
                            color = if (isLast) green else accent,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = item.message,
                            color = if (isLast) fg else fg.copy(alpha = 0.84f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                }

                // Active prompt line with blinking block cursor
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        text = if (isDone) "$ ready" else "$ booting",
                        color = if (isDone) green else dim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 7.dp, height = 13.dp)
                            .background((if (isDone) green else fg).copy(alpha = if (cursorAlpha > 0.45f) 1f else 0f)),
                    )
                }
            }
        }

        // Bottom segmented progress bar (16 sharp blocks)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            ) {
                val count = 20
                val gap = 3.dp.toPx()
                val cellW = (size.width - gap * (count - 1)) / count
                val filled = (progressAnim.value * count).toInt()
                for (i in 0 until count) {
                    val c = when {
                        i < filled && isDone -> green
                        i < filled -> fg
                        else -> subtle
                    }
                    drawRect(
                        color = c,
                        topLeft = Offset(i * (cellW + gap), 0f),
                        size = Size(cellW, size.height),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "127.0.0.1:30141",
                    color = dim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
                Text(
                    text = if (isDone) "TAP TO REPLAY" else "${(progressAnim.value * 100).toInt()}%",
                    color = dim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }
        }
    }
}
