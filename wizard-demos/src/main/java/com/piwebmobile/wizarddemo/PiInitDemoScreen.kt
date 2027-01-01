/**
 * Custom monochrome geek initialization page demo designed strictly to user specification:
 *
 * - Locked pure black (#000000) & pure white (#FFFFFF) aesthetic (except the Start button's
 *   default white-on-black inversion, brief launch flash, ultra-tiny gray status line, and the
 *   emerald-green completion freeze).
 * - Official upstream `@earendil-works/pi-coding-agent` (pi.dev) geometric monochrome π mark.
 * - Four identical full-width sharp-cornered boxes: Address, Import, Start (default white bg +
 *   black text; flips to black bg + white text after launch), Language (expandable 7-language
 *   selector with NO "Follow system" option; system locale only picks the initial default).
 * - On launch: ultra-tiny centered single-line gray status appears beneath the Language box,
 *   and printable ASCII characters spawn symmetrically from the top edge of the top box (with
 *   a matching gap, layered underneath the π mark) and the bottom edge of the bottom box.
 * - Spawn positions are uniformly random across columns; spawn counts follow a true Poisson
 *   distribution peaking strictly at k = 1 (lambda = 1.35); newly spawned characters discretely
 *   teleport-push older characters in the same column toward the top/bottom screen edges.
 * - Spawn rate accelerates exponentially with boot progress until ultra-hyper-speed (>1 full
 *   column flush/sec); when webpage loading finishes, generation freezes instantly -> brief
 *   pause -> all random characters flash emerald green -> brief pause -> instant cut into web.
 */
package com.piwebmobile.wizarddemo

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.delay

private val PureBlack = Color(0xFF000000)
private val PureWhite = Color(0xFFFFFFFF)
private val StatusGray = Color(0xFF7A7A7A)
private const val ASCII_WHITE_ARGB = 0xFFFFFFFF.toInt()
private const val ASCII_EMERALD_ARGB = 0xFF10E878.toInt()

private enum class DemoPhase {
    IDLE,
    RUNNING,
    FROZEN_WHITE,
    FROZEN_EMERALD,
    ENTERED_WEB,
}

/**
 * Primitive-backed discrete ASCII column push buffer (zero per-frame allocations).
 *
 * Row 0 in [upperCols] is closest to the top box edge and pushes upward toward the screen top.
 * Row 0 in [lowerCols] is closest to the bottom box edge and pushes downward toward the screen bottom.
 */
private class AsciiColumnField {
    var numCols: Int = 0
        private set
    var upperRows: Int = 0
        private set
    var lowerRows: Int = 0
        private set

    var upperCols: Array<CharArray> = emptyArray()
        private set
    var lowerCols: Array<CharArray> = emptyArray()
        private set

    fun ensureGrid(cols: Int, uRows: Int, lRows: Int) {
        val safeCols = cols.coerceAtLeast(1)
        val safeU = uRows.coerceAtLeast(1)
        val safeL = lRows.coerceAtLeast(1)
        if (safeCols == numCols && safeU == upperRows && safeL == lowerRows) return

        val nextUpper = Array(safeCols) { c ->
            CharArray(safeU) { r ->
                if (c < upperCols.size && r < upperCols[c].size) upperCols[c][r] else '\u0000'
            }
        }
        val nextLower = Array(safeCols) { c ->
            CharArray(safeL) { r ->
                if (c < lowerCols.size && r < lowerCols[c].size) lowerCols[c][r] else '\u0000'
            }
        }
        numCols = safeCols
        upperRows = safeU
        lowerRows = safeL
        upperCols = nextUpper
        lowerCols = nextLower
    }

    fun clear() {
        for (col in upperCols) col.fill('\u0000')
        for (col in lowerCols) col.fill('\u0000')
    }

    /**
     * Pushes a single printable ASCII character into a random column of either the upper or
     * lower zone, teleport-shifting existing characters in that column one discrete cell toward
     * the screen edge.
     */
    fun pushRandom(rng: Random) {
        if (numCols <= 0) return
        val isUpper = rng.nextBoolean()
        val colIndex = rng.nextInt(numCols)
        val ch = (33 + rng.nextInt(94)).toChar() // Printable ASCII 0x21 ('!') .. 0x7E ('~')
        val col = if (isUpper) upperCols[colIndex] else lowerCols[colIndex]
        for (r in col.lastIndex downTo 1) {
            col[r] = col[r - 1]
        }
        col[0] = ch
    }
}

/**
 * Knuth's exact Poisson sampler.
 * With [lambda] = 1.35: P(0)=0.259, P(1)=0.350 (unique peak at 1), P(2)=0.236, P(3)=0.106...
 */
private fun samplePoisson(rng: Random, lambda: Double = 1.35): Int {
    val limit = exp(-lambda)
    var k = 0
    var p = 1.0
    do {
        k++
        p *= rng.nextDouble()
    } while (p > limit)
    return k - 1
}

@Composable
fun PiInitDemoScreen() {
    var selectedLocale by remember { mutableStateOf(DemoLocale.resolveSystemDefault()) }
    val copy = copyFor(selectedLocale)
    val layoutDirection = if (selectedLocale.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    var manifestUrl by remember {
        mutableStateOf("https://github.com/successor-to-capitalism/pi-web-mobile/releases/latest/download/manifest.json")
    }
    var selectedArchiveName by remember { mutableStateOf<String?>(null) }
    var languageExpanded by remember { mutableStateOf(false) }

    var phase by remember { mutableStateOf(DemoPhase.IDLE) }
    var runId by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("") }
    var launchFlashAlpha by remember { mutableFloatStateOf(0f) }

    val field = remember { AsciiColumnField() }
    var frameTick by remember { mutableLongStateOf(0L) }

    // Measured root-relative layout geometry for exact symmetrical ASCII gaps
    var boxesTopPx by remember { mutableFloatStateOf(0f) }
    var boxesBottomPx by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current
    val gapPx = with(density) { 24.dp.toPx() }
    val cellWidthPx = with(density) { 11.dp.toPx() }
    val cellHeightPx = with(density) { 15.dp.toPx() }
    val asciiTextSizePx = with(density) { 11.sp.toPx() }

    // Subtle crisp entrance transition
    val entranceProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entranceProgress.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
    }

    // Brief launch-moment accent flash when clicking Start
    LaunchedEffect(runId) {
        if (runId == 0) return@LaunchedEffect
        launchFlashAlpha = 1f
        delay(110L)
        launchFlashAlpha = 0f
    }

    // Automated loading progress + status timeline + 4-beat finale choreography
    LaunchedEffect(runId) {
        if (runId == 0) return@LaunchedEffect
        phase = DemoPhase.RUNNING
        progress = 0f
        field.clear()
        frameTick++

        val totalDurationMs = 7_800L
        val startMs = System.currentTimeMillis()
        while (true) {
            val elapsed = System.currentTimeMillis() - startMs
            val p = (elapsed.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            progress = p
            statusText = when {
                p < 0.24f -> copyFor(selectedLocale).stFetch
                p < 0.38f -> copyFor(selectedLocale).stVerify
                p < 0.62f -> copyFor(selectedLocale).stExtract
                p < 0.80f -> copyFor(selectedLocale).stEngine
                p < 0.91f -> copyFor(selectedLocale).stAuth
                else -> copyFor(selectedLocale).stLoadingWeb
            }
            if (p >= 1f) break
            delay(32L)
        }

        // Beat 1: Webpage finished loading -> instant freeze while still white
        statusText = copyFor(selectedLocale).stReady
        phase = DemoPhase.FROZEN_WHITE
        frameTick++
        delay(420L)

        // Beat 2: All random characters turn emerald green and hold
        phase = DemoPhase.FROZEN_EMERALD
        frameTick++
        delay(580L)

        // Beat 3: Instant cut into local Pi-Web workspace
        phase = DemoPhase.ENTERED_WEB
    }

    // High-FPS discrete Poisson ASCII spawner (accelerates smoothly to ultra-hyper-speed)
    LaunchedEffect(phase, runId) {
        if (phase != DemoPhase.RUNNING) return@LaunchedEffect
        val rng = Random(System.nanoTime())
        var lastFrameNs = 0L
        var eventAccumulator = 0.0

        while (phase == DemoPhase.RUNNING) {
            withFrameNanos { frameNs ->
                if (lastFrameNs == 0L) {
                    lastFrameNs = frameNs
                    return@withFrameNanos
                }
                val dtSec = ((frameNs - lastFrameNs) / 1_000_000_000.0).coerceIn(0.0, 0.05)
                lastFrameNs = frameNs

                val p = progress.toDouble().coerceIn(0.0, 1.0)
                // Compute dynamic peak rate so near completion every column flushes >= 1.3x / sec
                val cols = field.numCols.coerceAtLeast(24)
                val avgRows = ((field.upperRows + field.lowerRows) * 0.5).coerceAtLeast(10.0)
                val peakCharsPerSec = (2.0 * cols * avgRows * 1.45).coerceAtLeast(1200.0)
                val peakEventsPerSec = peakCharsPerSec / 1.35 // Poisson(1.35) mean = 1.35
                val minEventsPerSec = 6.5
                val ratio = (peakEventsPerSec / minEventsPerSec).coerceAtLeast(10.0)
                // Exponential acceleration: calm start -> roaring hyper-speed near 100%
                val eventsPerSec = minEventsPerSec * ratio.pow(p.pow(1.18))

                eventAccumulator += eventsPerSec * dtSec
                val eventsToRun = eventAccumulator.toInt().coerceAtMost(240)
                if (eventsToRun > 0) {
                    eventAccumulator -= eventsToRun
                    var spawnedAny = false
                    for (e in 0 until eventsToRun) {
                        val count = samplePoisson(rng, 1.35)
                        for (c in 0 until count) {
                            field.pushRandom(rng)
                            spawnedAny = true
                        }
                    }
                    if (spawnedAny) {
                        frameTick++
                    }
                }
            }
        }
    }

    val asciiPaint = remember(asciiTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = asciiTextSizePx
            textAlign = Paint.Align.CENTER
            color = ASCII_WHITE_ARGB
        }
    }
    val singleCharBuf = remember { CharArray(1) }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        if (phase == DemoPhase.ENTERED_WEB) {
            // Instant cut into simulated local Pi-Web workspace (with Replay to preview again)
            EnteredWorkspaceMock(
                copy = copy,
                onReplay = {
                    field.clear()
                    progress = 0f
                    statusText = ""
                    languageExpanded = false
                    phase = DemoPhase.IDLE
                    runId = 0
                    frameTick++
                },
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PureBlack)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // Layer 0: Symmetrical Upper & Lower Discrete ASCII Stream (underneath the π logo)
                if (phase == DemoPhase.RUNNING || phase == DemoPhase.FROZEN_WHITE || phase == DemoPhase.FROZEN_EMERALD) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        @Suppress("UNUSED_VARIABLE")
                        val tick = frameTick

                        if (boxesTopPx <= 0f || boxesBottomPx <= 0f || size.width <= 0f || size.height <= 0f) {
                            return@Canvas
                        }

                        val upperOriginY = (boxesTopPx - gapPx).coerceAtLeast(cellHeightPx)
                        val lowerOriginY = (boxesBottomPx + gapPx).coerceAtMost(size.height - cellHeightPx)
                        val cols = (size.width / cellWidthPx).toInt().coerceAtLeast(1)
                        val uRows = (upperOriginY / cellHeightPx).toInt().coerceAtLeast(1)
                        val lRows = ((size.height - lowerOriginY) / cellHeightPx).toInt().coerceAtLeast(1)
                        field.ensureGrid(cols, uRows, lRows)

                        val gridWidth = cols * cellWidthPx
                        val startX = (size.width - gridWidth) * 0.5f + cellWidthPx * 0.5f
                        val fontMetrics = asciiPaint.fontMetrics
                        val descent = fontMetrics.descent
                        asciiPaint.color = if (phase == DemoPhase.FROZEN_EMERALD) {
                            ASCII_EMERALD_ARGB
                        } else {
                            ASCII_WHITE_ARGB
                        }

                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            // Upper half: row 0 starts at (boxesTopPx - gapPx), pushes UPWARD to screen top
                            for (c in 0 until field.numCols) {
                                val col = field.upperCols[c]
                                val x = startX + c * cellWidthPx
                                for (r in 0 until field.upperRows) {
                                    val ch = col[r]
                                    if (ch != '\u0000') {
                                        singleCharBuf[0] = ch
                                        val baselineY = upperOriginY - r * cellHeightPx - descent
                                        if (baselineY + cellHeightPx >= 0f) {
                                            nc.drawText(singleCharBuf, 0, 1, x, baselineY, asciiPaint)
                                        }
                                    }
                                }
                            }
                            // Lower half: row 0 starts at (boxesBottomPx + gapPx), pushes DOWNWARD to screen bottom
                            for (c in 0 until field.numCols) {
                                val col = field.lowerCols[c]
                                val x = startX + c * cellWidthPx
                                for (r in 0 until field.lowerRows) {
                                    val ch = col[r]
                                    if (ch != '\u0000') {
                                        singleCharBuf[0] = ch
                                        val baselineY = lowerOriginY + (r + 1) * cellHeightPx - descent
                                        if (baselineY - cellHeightPx <= size.height) {
                                            nc.drawText(singleCharBuf, 0, 1, x, baselineY, asciiPaint)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Layer 1: Center Monochrome Stack (π Logo -> 4 Identical Boxes -> Tiny Gray Status Line)
                val controlsLocked = phase != DemoPhase.IDLE
                val enter = entranceProgress.value

                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp)
                        .graphicsLayer {
                            alpha = enter
                            translationY = (1f - enter) * 14f
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Official upstream pi-coding-agent (pi.dev) geometric monochrome π mark
                    // Drawn on Layer 1 above the upper ASCII canvas with a crisp black halo so
                    // characters flow cleanly underneath π without visually fusing into its edges.
                    PiCodingAgentMark(
                        modifier = Modifier.size(92.dp),
                    )

                    Spacer(modifier = Modifier.height(40.dp))

                    // The 4 identical full-width sharp boxes (measured for exact symmetrical ASCII gaps)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                val topY = coords.positionInRoot().y
                                boxesTopPx = topY
                                boxesBottomPx = topY + coords.size.height.toFloat()
                            },
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Box 1: Address (full-width input box, black bg, white text & border)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .background(PureBlack)
                                .border(1.dp, PureWhite)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = copy.addressLabel,
                                color = PureWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (manifestUrl.isEmpty()) {
                                    Text(
                                        text = copy.addressPlaceholder,
                                        color = StatusGray,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = manifestUrl,
                                    onValueChange = { if (!controlsLocked) manifestUrl = it },
                                    enabled = !controlsLocked,
                                    singleLine = true,
                                    cursorBrush = SolidColor(PureWhite),
                                    textStyle = TextStyle(
                                        color = PureWhite,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        // Box 2: Import (full-width box, black bg, white text & border)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .background(PureBlack)
                                .border(1.dp, PureWhite)
                                .clickable(
                                    enabled = !controlsLocked,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    selectedArchiveName = if (selectedArchiveName == null) {
                                        "rootfs-arm64.tar.zst"
                                    } else {
                                        null
                                    }
                                }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val importText = if (selectedArchiveName != null) {
                                "${copy.importLabel} · ${copy.importSelectedPrefix}: $selectedArchiveName"
                            } else {
                                copy.importLabel
                            }
                            Text(
                                text = importText,
                                color = PureWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Box 3: Start (default WHITE bg + BLACK text; clicked -> BLACK bg + WHITE text)
                        val startBg by animateColorAsState(
                            targetValue = if (phase == DemoPhase.IDLE) PureWhite else PureBlack,
                            animationSpec = tween(durationMillis = 120),
                            label = "startBg",
                        )
                        val startFg by animateColorAsState(
                            targetValue = if (phase == DemoPhase.IDLE) PureBlack else PureWhite,
                            animationSpec = tween(durationMillis = 120),
                            label = "startFg",
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .background(startBg)
                                .border(
                                    width = if (launchFlashAlpha > 0.5f) 2.dp else 1.dp,
                                    color = PureWhite,
                                )
                                .clickable(
                                    enabled = !controlsLocked,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    languageExpanded = false
                                    runId++
                                }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (phase == DemoPhase.IDLE) copy.startLabel else copy.startingLabel,
                                color = startFg,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        // Box 4: Language (full-width box, black bg, white text & border; expands 7 languages, NO system option)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .background(PureBlack)
                                .border(1.dp, PureWhite)
                                .clickable(
                                    enabled = !controlsLocked,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    languageExpanded = !languageExpanded
                                }
                                .padding(horizontal = 14.dp),
                        ) {
                            Text(
                                text = "${copy.languageLabel} · ${selectedLocale.nativeLabel}",
                                color = PureWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.Center),
                            )
                            Text(
                                text = if (languageExpanded) "−" else "+",
                                color = PureWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    }

                    // Expandable 7-language drawer (no "Follow system" entry)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = languageExpanded && !controlsLocked,
                        enter = expandVertically(tween(180, easing = FastOutSlowInEasing)) + fadeIn(tween(140)),
                        exit = shrinkVertically(tween(150, easing = FastOutSlowInEasing)) + fadeOut(tween(100)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(PureBlack)
                                .border(1.dp, PureWhite),
                        ) {
                            DemoLocale.entries.forEachIndexed { idx, loc ->
                                val isSelected = loc == selectedLocale
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(38.dp)
                                        .background(PureBlack)
                                        .clickable {
                                            selectedLocale = loc
                                            languageExpanded = false
                                        }
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = loc.nativeLabel,
                                        color = PureWhite,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                    Text(
                                        text = if (isSelected) "●" else "",
                                        color = PureWhite,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                    )
                                }
                                if (idx < DemoLocale.entries.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(0.5.dp)
                                            .background(PureWhite.copy(alpha = 0.28f)),
                                    )
                                }
                            }
                        }
                    }

                    // Ultra-tiny centered single-line gray status text directly beneath the Language box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (phase != DemoPhase.IDLE && statusText.isNotEmpty()) {
                            AnimatedContent(
                                targetState = statusText,
                                transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(90)) },
                                label = "miniStatus",
                            ) { line ->
                                Text(
                                    text = line,
                                    color = StatusGray,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .background(PureBlack)
                                        .padding(horizontal = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Official upstream `@earendil-works/pi-coding-agent` (pi.dev) monochrome geometric π mark.
 *
 * Exact normalized geometry from `https://pi.dev/` (`viewBox="0 0 560 560"`):
 * - Main polygon: `M420 280 H280 V140 H140 V280 H280 V420 H140 V560 H0 V0 H420 V280 Z`
 * - Lower-right leg: `M560 560 H420 V280 H560 V560 Z`
 *
 * Renders a crisp black knockout halo first so random ASCII characters flowing underneath
 * the logo never fuse with the pure white geometric edges.
 */
@Composable
private fun PiCodingAgentMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = minOf(size.width, size.height) / 4f
        val ox = (size.width - u * 4f) * 0.5f
        val oy = (size.height - u * 4f) * 0.5f

        val mainPath = Path().apply {
            moveTo(ox + 3f * u, oy + 2f * u)
            lineTo(ox + 2f * u, oy + 2f * u)
            lineTo(ox + 2f * u, oy + 1f * u)
            lineTo(ox + 1f * u, oy + 1f * u)
            lineTo(ox + 1f * u, oy + 2f * u)
            lineTo(ox + 2f * u, oy + 2f * u)
            lineTo(ox + 2f * u, oy + 3f * u)
            lineTo(ox + 1f * u, oy + 3f * u)
            lineTo(ox + 1f * u, oy + 4f * u)
            lineTo(ox + 0f * u, oy + 4f * u)
            lineTo(ox + 0f * u, oy + 0f * u)
            lineTo(ox + 3f * u, oy + 0f * u)
            close()
        }

        val legTopLeft = Offset(ox + 3f * u, oy + 2f * u)
        val legSize = Size(u, 2f * u)

        // Tight black matte knockout so underlying ASCII characters stay cleanly separated
        val haloWidth = 4.dp.toPx()
        drawPath(
            path = mainPath,
            color = PureBlack,
            style = Stroke(width = haloWidth, join = StrokeJoin.Miter),
        )
        drawRect(
            color = PureBlack,
            topLeft = legTopLeft,
            size = legSize,
            style = Stroke(width = haloWidth, join = StrokeJoin.Miter),
        )

        // Pure white official pi-coding-agent silhouette
        drawPath(path = mainPath, color = PureWhite)
        drawRect(color = PureWhite, topLeft = legTopLeft, size = legSize)
    }
}

@Composable
private fun EnteredWorkspaceMock(
    copy: DemoCopy,
    onReplay: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            PiCodingAgentMark(modifier = Modifier.size(52.dp))
            Text(
                text = copy.webLoadedTitle,
                color = PureWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
            Text(
                text = copy.webLoadedSub,
                color = StatusGray,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .background(PureWhite)
                    .clickable(onClick = onReplay),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = copy.replayLabel,
                    color = PureBlack,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
