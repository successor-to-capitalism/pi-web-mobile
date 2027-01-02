// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Swiss Minimal startup splash view integrated into [WorkspaceScreen].
 *
 * Adapted directly from Demo 1 (Swiss Minimal): clean theme-aware canvas (pure #FFFFFF on Light),
 * architectural crosshair guides with corner calibration ticks, precision stroke-drawn `π` emblem
 * with breathing accent anchor square, restrained letter-spacing reveal, razor-thin 2dp progress
 * bar with shimmer sweep driven by real engine/auth/web readiness, and quiet recovery actions
 * surfaced only when the engine is stopped or authentication fails.
 */
package com.piwebmobile.ui.workspace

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.browser.WebAuthState
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import com.piwebmobile.ui.theme.PiWebPalette
import com.piwebmobile.ui.theme.PiWebSharpShape
import com.piwebmobile.ui.theme.piWebSecondaryButtonColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WorkspaceSplashView(
    enginePhase: EnginePhase,
    engineDetail: String,
    authState: WebAuthState,
    webLoadProgress: Int,
    onStartEngine: () -> Unit,
    onRestartEngine: () -> Unit,
    onRetryAuth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalAppStrings.current
    val bg = PiWebPalette.Bg
    val ink = PiWebPalette.Text
    val muted = PiWebPalette.TextMuted
    val hairline = PiWebPalette.BorderSubtle
    val accent = PiWebPalette.Accent
    val danger = PiWebPalette.Danger
    val glintColor = if (PiWebPalette.current.isDark) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.65f)

    val isErrorState = enginePhase == EnginePhase.ERROR ||
        enginePhase == EnginePhase.STOPPED ||
        authState is WebAuthState.Failed

    val isReady = enginePhase == EnginePhase.RUNNING && authState is WebAuthState.Authenticated

    val targetProgress = remember(enginePhase, engineDetail, authState, webLoadProgress) {
        when {
            enginePhase == EnginePhase.STOPPED -> 0f
            enginePhase == EnginePhase.ERROR -> 0.18f
            enginePhase == EnginePhase.STARTING || enginePhase == EnginePhase.RECOVERING -> {
                val secsMatch = Regex("""\((\d+)s\)""").find(engineDetail)
                val secs = secsMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                when {
                    secs != null -> (0.45f + (secs.coerceIn(0, 12) / 12f) * 0.30f)
                    engineDetail.contains("Waiting", ignoreCase = true) -> 0.42f
                    else -> 0.24f
                }
            }
            authState is WebAuthState.Failed -> 0.78f
            authState !is WebAuthState.Authenticated -> 0.84f
            else -> (0.88f + (webLoadProgress.coerceIn(0, 100) / 100f) * 0.12f).coerceIn(0.88f, 1f)
        }
    }

    val stageLabel = when {
        enginePhase == EnginePhase.STOPPED -> s.notifStopped
        enginePhase == EnginePhase.ERROR -> engineDetail.ifBlank { s.notifError }
        enginePhase == EnginePhase.RECOVERING -> s.notifRecovering
        enginePhase == EnginePhase.STARTING -> fmt(s.engineWakingUpFmt, "detail" to engineDetail)
        authState is WebAuthState.Failed -> fmt(s.authFailedFmt, "message" to authState.message)
        authState is WebAuthState.Authenticating || authState is WebAuthState.Idle -> s.silentAuthenticating
        else -> s.connectingLocalPiWeb
    }

    val guideReveal = remember { Animatable(0f) }
    val strokeProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val bootProgress = remember { Animatable(0.08f) }

    LaunchedEffect(Unit) {
        launch {
            guideReveal.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
            delay(1800)
            guideReveal.animateTo(0.28f, tween(900, easing = FastOutSlowInEasing))
        }
        launch {
            delay(140)
            strokeProgress.animateTo(
                1f,
                tween(1050, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            )
        }
        launch {
            delay(620)
            wordmarkAlpha.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(targetProgress) {
        val next = if (targetProgress == 0f) 0f else maxOf(targetProgress, bootProgress.value.coerceAtMost(targetProgress))
        bootProgress.animateTo(
            targetValue = next,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        )
    }

    val infinite = rememberInfiniteTransition(label = "swissSplashBreath")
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
        modifier = modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Ultra-minimal architectural crosshair guide lines & calibration ticks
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

        // Center π emblem + typographic lockup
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

                // Top bar of π (0.00 -> 0.40)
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

                // Single accent square anchor dot at top-right once mark settles
                if (p > 0.85f) {
                    val dotAlpha = ((p - 0.85f) / 0.15f).coerceIn(0f, 1f) * idlePulse
                    val dotSize = 5.dp.toPx()
                    drawRect(
                        color = (if (isErrorState) danger else accent).copy(alpha = dotAlpha),
                        topLeft = Offset(w * 0.86f - dotSize * 0.5f, h * 0.10f),
                        size = Size(dotSize, dotSize),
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

        // Bottom minimal progress bar, stage caption, and error-only recovery actions
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 36.dp, vertical = 34.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = stageLabel,
                transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                label = "swissBootStage",
            ) { label ->
                Text(
                    text = label,
                    color = when {
                        isErrorState -> danger
                        isReady -> accent
                        else -> muted
                    },
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.2.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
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
                    color = if (isErrorState) danger else accent,
                    size = Size(fillW, trackH),
                )
                if (!isErrorState && bootProgress.value < 0.99f && fillW > 8f) {
                    val glintX = (size.width * shimmerSweep).coerceIn(0f, fillW)
                    drawRect(
                        color = glintColor,
                        topLeft = Offset((glintX - 10.dp.toPx()).coerceAtLeast(0f), 0f),
                        size = Size(
                            16.dp.toPx().coerceAtMost(fillW),
                            trackH,
                        ),
                    )
                }
            }

            if (isErrorState) {
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (enginePhase == EnginePhase.STOPPED || enginePhase == EnginePhase.ERROR) {
                        Button(
                            shape = PiWebSharpShape,
                            onClick = onStartEngine,
                        ) {
                            Text(s.start)
                        }
                    }
                    Button(
                        shape = PiWebSharpShape,
                        colors = piWebSecondaryButtonColors(),
                        onClick = onRestartEngine,
                    ) {
                        Text(s.restartEngine)
                    }
                    if (authState is WebAuthState.Failed && enginePhase == EnginePhase.RUNNING) {
                        Button(
                            shape = PiWebSharpShape,
                            onClick = onRetryAuth,
                        ) {
                            Text(s.retryAuth)
                        }
                    }
                }
            }
        }
    }
}
