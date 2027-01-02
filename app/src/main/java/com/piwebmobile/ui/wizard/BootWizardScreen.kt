// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * First-launch initialization screen with monochrome geek aesthetics and full end-to-end automation.
 *
 * Visual & behavioral specification:
 * - Locked pure black (#000000) and pure white (#FFFFFF) canvas (except Start's default white-bg
 *   inversion, brief launch border flash, ultra-tiny centered gray status line, and the emerald-green
 *   completion flash).
 * - Official upstream `@earendil-works/pi-coding-agent` (pi.dev) geometric monochrome π emblem.
 * - Four identical full-width sharp-cornered boxes: Address, Import (SAF local archive picker),
 *   Start (default white bg + black text -> flips to black bg + white text on launch), and Language
 *   (expandable 7-language list with NO "Follow system" entry; system locale only selects initial default).
 * - Clicking Start runs the entire pipeline automatically without manual start/enter buttons:
 *   acquire Rootfs (local archive or online manifest) -> verify -> extract -> auto-start EngineService
 *   -> prewarm GeckoRuntime & silent HttpOnly Cookie auth -> preload local Pi-Web -> freeze ASCII
 *   stream (3000ms white hold) -> flash all ASCII characters emerald green (260ms)
 *   -> instant cut into the already-loaded Pi-Web workspace.
 * - On any runtime initialization error: ASCII stream freezes (3000ms white hold) -> all text turns
 *   crimson red (260ms) -> instant cut into a full-screen scrollable plain-text error log view
 *   styled like raw.githubusercontent.com (Back returns to the init screen).
 */
package com.piwebmobile.ui.wizard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piwebmobile.BuildConfig
import com.piwebmobile.app.AppContainer
import com.piwebmobile.browser.WebAuthState
import com.piwebmobile.engine.EnginePhase
import com.piwebmobile.engine.EngineService
import com.piwebmobile.engine.EngineStateHolder
import com.piwebmobile.engine.RootfsInstallState
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.AppLocale
import com.piwebmobile.i18n.LocalAppLocale
import com.piwebmobile.i18n.LocalAppStrings
import com.piwebmobile.i18n.fmt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val PureBlack = Color(0xFF000000)
private val PureWhite = Color(0xFFFFFFFF)
private val StatusGray = Color(0xFF7A7A7A)
private val ErrorRed = Color(0xFFFF3B30)
private const val ASCII_WHITE_ARGB = 0xFFFFFFFF.toInt()
private const val ASCII_EMERALD_ARGB = 0xFF10E878.toInt()
private const val ASCII_ERROR_RED_ARGB = 0xFFFF3B30.toInt()

// Finale freeze timing: white freeze doubled (3000ms), emerald/red flash hold (260ms)
private const val FINALE_WHITE_FREEZE_MS = 3_000L
private const val FINALE_EMERALD_HOLD_MS = 260L
private const val FINALE_ERROR_RED_HOLD_MS = 260L
private const val MIN_REQUIRED_FREE_GB = 2.0

private val WIZARD_ANSI_ESCAPE_REGEX = Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]")

private enum class WizardLaunchPhase {
    IDLE,
    RUNNING,
    FROZEN_WHITE,
    FROZEN_EMERALD,
    FROZEN_ERROR_WHITE,
    FROZEN_ERROR_RED,
    ERROR_LOG,
}

/**
 * Primitive-backed discrete ASCII column push buffer (zero per-frame allocations).
 *
 * Row 0 in [upperCols] sits at `(boxesTop - gap)` and shifts upward toward the screen top.
 * Row 0 in [lowerCols] sits at `(boxesBottom + gap)` and shifts downward toward the screen bottom.
 */
private class WizardAsciiField {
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
     * Spawns a printable ASCII char (0x21..0x7E) into a uniformly random column of either
     * the upper or lower band and discretely teleports existing characters in that column
     * one cell toward the edge.
     */
    fun pushRandom(rng: Random) {
        if (numCols <= 0) return
        val isUpper = rng.nextBoolean()
        val colIndex = rng.nextInt(numCols)
        val ch = (33 + rng.nextInt(94)).toChar()
        val col = if (isUpper) upperCols[colIndex] else lowerCols[colIndex]
        for (r in col.lastIndex downTo 1) {
            col[r] = col[r - 1]
        }
        col[0] = ch
    }
}

/**
 * Knuth's exact Poisson sampler with lambda = 1.35 (unique mode strictly at k = 1).
 */
private fun samplePoissonCount(rng: Random, lambda: Double = 1.35): Int {
    val limit = exp(-lambda)
    var k = 0
    var p = 1.0
    do {
        k++
        p *= rng.nextDouble()
    } while (p > limit)
    return k - 1
}

private fun resolveSafFileName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "rootfs.tar.zst" } ?: "rootfs.tar.zst"
}

@Composable
fun BootWizardScreen(
    container: AppContainer,
    onReadyContinue: () -> Unit = {},
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val currentLocale = LocalAppLocale.current
    val scope = rememberCoroutineScope()

    val settings by container.preferencesStore.settingsFlow.collectAsState(initial = null)
    val installState by container.rootfsManager.state.collectAsState()
    val engineStatus by EngineStateHolder.status.collectAsState()
    val authState by container.geckoRuntimeHolder.authState.collectAsState()
    val tabSnapshot by container.webTabManager.snapshot.collectAsState()

    val isArm64 = remember { Build.SUPPORTED_ABIS.any { it == "arm64-v8a" } }

    var manifestUrlInput by remember(settings?.manifestUrl) {
        mutableStateOf(
            settings?.manifestUrl?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_ROOTFS_MANIFEST_URL,
        )
    }
    var selectedLocalUri by remember { mutableStateOf<Uri?>(null) }
    var selectedLocalName by remember { mutableStateOf<String?>(null) }
    var languageExpanded by remember { mutableStateOf(false) }

    var launchPhase by remember { mutableStateOf(WizardLaunchPhase.IDLE) }
    var runId by remember { mutableIntStateOf(0) }
    var smoothProgress by remember { mutableFloatStateOf(0f) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var errorLogReport by remember { mutableStateOf("") }
    var launchFlashActive by remember { mutableStateOf(false) }

    val field = remember { WizardAsciiField() }
    var frameTick by remember { mutableLongStateOf(0L) }

    // Measured root-relative top/bottom bounds of the 4 boxes for symmetrical ASCII spacing
    var boxesTopPx by remember { mutableFloatStateOf(0f) }
    var boxesBottomPx by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current
    // Tight CLI character matrix spacing + symmetrical upper/lower gap
    val gapPx = with(density) { 20.dp.toPx() }
    val cellWidthPx = with(density) { 7.2.dp.toPx() }
    val cellHeightPx = with(density) { 11.5.dp.toPx() }
    val asciiTextSizePx = with(density) { 11.sp.toPx() }

    // Crisp subtle page entrance
    val entranceProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entranceProgress.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
    }

    // Brief border flash at the instant Start is clicked
    LaunchedEffect(runId) {
        if (runId == 0) return@LaunchedEffect
        launchFlashActive = true
        delay(110L)
        launchFlashActive = false
    }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            selectedLocalUri = uri
            selectedLocalName = resolveSafFileName(context, uri)
            errorMessage = null
        }
    }

    fun copyErrorToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Pi-Web Init Error", text))
        Toast.makeText(context, AppI18n.strings().copiedToClipboard, Toast.LENGTH_SHORT).show()
    }

    suspend fun stopAllProotSessionsForRootfsOp() {
        container.terminalSessionManager.closeAllBashSessionsAndWait()
        if (EngineStateHolder.status.value.phase != EnginePhase.STOPPED) {
            EngineService.stop(context)
            withTimeoutOrNull(12_000L) {
                EngineStateHolder.status.first {
                    it.phase == EnginePhase.STOPPED || it.phase == EnginePhase.ERROR
                }
            }
            delay(300L)
        }
    }

    // Map live real backend states into a monotonic progress value [0f .. 1f]
    val activeTab = tabSnapshot.activeTab
    val realStageProgress = remember(installState, engineStatus.phase, engineStatus.detail, authState, activeTab?.progress, activeTab?.isLoading) {
        when {
            launchPhase == WizardLaunchPhase.FROZEN_WHITE || launchPhase == WizardLaunchPhase.FROZEN_EMERALD -> 1f
            installState is RootfsInstallState.FetchingManifest -> 0.06f
            installState is RootfsInstallState.Downloading -> {
                val st = installState as RootfsInstallState.Downloading
                if (st.totalBytes > 0L) {
                    val f = (st.downloadedBytes.toFloat() / st.totalBytes.toFloat()).coerceIn(0f, 1f)
                    0.08f + f * 0.34f
                } else {
                    0.22f
                }
            }
            installState is RootfsInstallState.Verifying -> 0.46f
            installState is RootfsInstallState.Extracting -> 0.56f
            engineStatus.phase == EnginePhase.STARTING || engineStatus.phase == EnginePhase.RECOVERING -> {
                val secs = Regex("""\((\d+)s\)""").find(engineStatus.detail)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (secs != null) {
                    0.74f + (secs.coerceIn(0, 12) / 12f) * 0.14f
                } else {
                    0.76f
                }
            }
            engineStatus.phase == EnginePhase.RUNNING && authState !is WebAuthState.Authenticated -> 0.90f
            engineStatus.phase == EnginePhase.RUNNING && authState is WebAuthState.Authenticated -> {
                val webP = (activeTab?.progress ?: 0).coerceIn(0, 100) / 100f
                (0.93f + webP * 0.07f).coerceIn(0.93f, 1f)
            }
            else -> 0.04f
        }
    }

    LaunchedEffect(realStageProgress, launchPhase) {
        if (launchPhase == WizardLaunchPhase.RUNNING && realStageProgress > smoothProgress) {
            smoothProgress = realStageProgress
        } else if (launchPhase == WizardLaunchPhase.FROZEN_WHITE || launchPhase == WizardLaunchPhase.FROZEN_EMERALD) {
            smoothProgress = 1f
        }
    }

    // Gentle monotonic creep during long unquantified phases (e.g. local tar extraction / cold Node boot)
    // so the ASCII spawn rate keeps visibly accelerating into ultra-hyper-speed
    LaunchedEffect(launchPhase, runId) {
        if (launchPhase != WizardLaunchPhase.RUNNING) return@LaunchedEffect
        while (launchPhase == WizardLaunchPhase.RUNNING) {
            delay(180L)
            val cap = when {
                installState is RootfsInstallState.Extracting -> 0.72f
                engineStatus.phase == EnginePhase.STARTING || engineStatus.phase == EnginePhase.RECOVERING -> 0.89f
                engineStatus.phase == EnginePhase.RUNNING && authState is WebAuthState.Authenticated -> 0.99f
                else -> smoothProgress
            }
            if (smoothProgress < cap) {
                smoothProgress = (smoothProgress + 0.008f).coerceAtMost(cap)
            }
        }
    }

    // Single-line ultra-tiny gray status text reflecting the latest real stage
    val liveStatusLine = remember(
        launchPhase,
        errorMessage,
        installState,
        engineStatus.phase,
        engineStatus.detail,
        authState,
        s,
    ) {
        when {
            !errorMessage.isNullOrBlank() -> errorMessage.orEmpty()
            launchPhase == WizardLaunchPhase.FROZEN_WHITE || launchPhase == WizardLaunchPhase.FROZEN_EMERALD ->
                s.wizardInitReadyStatus
            launchPhase == WizardLaunchPhase.IDLE -> ""
            installState is RootfsInstallState.FetchingManifest -> s.wizardFetchingManifest
            installState is RootfsInstallState.Downloading -> {
                val st = installState as RootfsInstallState.Downloading
                if (st.totalBytes > 0L) {
                    val f = (st.downloadedBytes.toFloat() / st.totalBytes.toFloat()).coerceIn(0f, 1f)
                    val mbDone = st.downloadedBytes / (1024.0 * 1024.0)
                    val mbTotal = st.totalBytes / (1024.0 * 1024.0)
                    val mode = if (st.resumed) s.wizardResumingDownload else s.wizardDownloading
                    fmt(
                        s.wizardDownloadProgressFmt,
                        "mode" to mode,
                        "done" to "%.1f".format(mbDone),
                        "total" to "%.1f".format(mbTotal),
                        "percent" to (f * 100).toInt(),
                    )
                } else {
                    fmt(
                        s.wizardDownloadedUnknownFmt,
                        "done" to "%.1f".format(st.downloadedBytes / (1024.0 * 1024.0)),
                    )
                }
            }
            installState is RootfsInstallState.Verifying -> (installState as RootfsInstallState.Verifying).message
            installState is RootfsInstallState.Extracting -> {
                val st = installState as RootfsInstallState.Extracting
                fmt(s.wizardExtractingFmt, "stage" to st.stage, "detail" to st.detail).trim()
            }
            engineStatus.phase == EnginePhase.STARTING || engineStatus.phase == EnginePhase.RECOVERING ->
                fmt(s.engineWakingUpFmt, "detail" to engineStatus.detail)
            authState is WebAuthState.Failed ->
                fmt(s.authFailedFmt, "message" to (authState as WebAuthState.Failed).message)
            engineStatus.phase == EnginePhase.RUNNING && authState !is WebAuthState.Authenticated ->
                s.silentAuthenticating
            engineStatus.phase == EnginePhase.RUNNING && authState is WebAuthState.Authenticated ->
                s.connectingLocalPiWeb
            else -> s.wizardInitStarting
        }
    }

    fun buildFullErrorLogReport(
        summary: String,
        throwable: Throwable,
        sourceDesc: String,
        freeGb: Double?,
    ): String {
        val ts = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        }.getOrDefault("")
        val cleanLogs = container.logStore.recentLines.value.map { line ->
            WIZARD_ANSI_ESCAPE_REGEX.replace(line, "")
        }
        return buildString {
            appendLine("=== Pi-Web Mobile Initialization Error Log ===")
            if (ts.isNotEmpty()) appendLine("Timestamp : $ts")
            appendLine("Device    : ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("ABIs      : ${Build.SUPPORTED_ABIS.joinToString()}")
            if (freeGb != null) appendLine("FreeSpace : ${"%.2f".format(freeGb)} GB")
            appendLine("Source    : $sourceDesc")
            appendLine("Stage     : install=${installState.javaClass.simpleName}, engine=${engineStatus.phase}, auth=${authState.javaClass.simpleName}")
            appendLine()
            appendLine("--- Error Summary ---")
            appendLine(summary)
            appendLine()
            appendLine("--- Stack Trace ---")
            appendLine(throwable.stackTraceToString().trimEnd())
            appendLine()
            appendLine("--- Engine & Host Logs (${cleanLogs.size} lines) ---")
            if (cleanLogs.isEmpty()) {
                appendLine("(no engine logs recorded)")
            } else {
                cleanLogs.forEach { appendLine(it) }
            }
        }.let { container.authSecretManager.redact(it) }
    }

    // Real automated end-to-end launch orchestration
    LaunchedEffect(runId) {
        if (runId == 0) return@LaunchedEffect

        launchPhase = WizardLaunchPhase.RUNNING
        smoothProgress = 0.03f
        errorMessage = null
        errorLogReport = ""
        field.clear()
        frameTick++

        val localUri = selectedLocalUri
        val trimmedUrl = manifestUrlInput.trim()
        val sourceDesc = when {
            localUri != null -> "local:${selectedLocalName ?: localUri}"
            trimmedUrl.isNotEmpty() -> trimmedUrl
            else -> "(none)"
        }
        var measuredFreeGb: Double? = null

        try {
            if (!isArm64) {
                errorMessage = fmt(AppI18n.strings().wizardArchUnsupportedFmt, "abis" to Build.SUPPORTED_ABIS.joinToString())
                launchPhase = WizardLaunchPhase.IDLE
                return@LaunchedEffect
            }

            val freeGb = container.rootfsManager.availableStorageBytes() / (1024.0 * 1024.0 * 1024.0)
            measuredFreeGb = freeGb
            if (freeGb < MIN_REQUIRED_FREE_GB) {
                errorMessage = fmt(AppI18n.strings().wizardFreeSpaceFmt, "gb" to "%.2f".format(freeGb))
                launchPhase = WizardLaunchPhase.IDLE
                return@LaunchedEffect
            }

            // Step 1: Acquire & extract Rootfs if not yet installed (or if user explicitly selected a local archive)
            val alreadyInstalled = container.rootfsManager.isInstalled()

            if (localUri != null) {
                container.rootfsManager.installOrUpdateFromSafUri(
                    uri = localUri,
                    onBeforeSwapStopEngine = { stopAllProotSessionsForRootfsOp() },
                )
                val bundled = container.rootfsManager.consumeLastBundledRestore()
                if (bundled != null && bundled.hasAny) {
                    val parts = buildList {
                        if (bundled.workspaceRestored) add("/workspace (${bundled.workspaceFiles})")
                        if (bundled.piAgentRestored) add("~/.pi/agent (${bundled.piAgentFiles})")
                    }.joinToString(" · ")
                    Toast.makeText(
                        context,
                        fmt(AppI18n.strings().rootfsBundledDataRestoredFmt, "items" to parts),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } else if (!alreadyInstalled) {
                if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
                    errorMessage = AppI18n.strings().wizardInitSourceRequired
                    launchPhase = WizardLaunchPhase.IDLE
                    return@LaunchedEffect
                }
                container.rootfsManager.installOrUpdateFromManifest(
                    manifestUrl = trimmedUrl,
                    onBeforeSwapStopEngine = { stopAllProotSessionsForRootfsOp() },
                )
            }

            // Step 2: Start EngineService and prewarm GeckoRuntime ONLY after Rootfs extraction finishes
            container.logStore.resetTimer()
            container.geckoRuntimeHolder.syncUserScript(container.userScriptManager.currentScript())
            container.webTabManager.preloadPersistedTabs()
            withContext(Dispatchers.Main) {
                container.geckoRuntimeHolder.getOrCreateRuntime()
            }
            EngineService.start(context)

            // Step 3: Wait for PRoot + Pi-Web engine to reach RUNNING
            val finalEngineStatus = EngineStateHolder.status.first {
                it.phase == EnginePhase.RUNNING || it.phase == EnginePhase.ERROR
            }
            if (finalEngineStatus.phase == EnginePhase.ERROR) {
                throw IllegalStateException(finalEngineStatus.detail.ifBlank { AppI18n.strings().notifError })
            }

            // Step 4: Silent HttpOnly Cookie auth
            val authResult = container.geckoRuntimeHolder.ensureAuthenticated(forceRefresh = true)
            if (authResult.isFailure) {
                val msg = authResult.exceptionOrNull()?.message ?: "auth failed"
                throw IllegalStateException(fmt(AppI18n.strings().authFailedFmt, "message" to msg))
            }

            // Step 5: Preload local Pi-Web in GeckoView and wait until first page finishes loading
            container.webTabManager.initializeAndLoadAfterAuth()
            withTimeoutOrNull(2_800L) {
                container.webTabManager.snapshot.first { snap ->
                    val tab = snap.activeTab
                    tab != null && !tab.isLoading && tab.progress >= 100
                }
            }

            // Step 6: Finale choreography
            // Beat 1: Instant dead-stop freeze while white (>= 5x emerald duration)
            smoothProgress = 1f
            launchPhase = WizardLaunchPhase.FROZEN_WHITE
            frameTick++
            delay(FINALE_WHITE_FREEZE_MS)

            // Beat 2: All random ASCII characters turn emerald green and hold briefly
            launchPhase = WizardLaunchPhase.FROZEN_EMERALD
            frameTick++
            delay(FINALE_EMERALD_HOLD_MS)

            // Beat 3: Instant cut straight into the already-loaded local Pi-Web workspace
            onReadyContinue()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            val rawMsg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            val summary = fmt(AppI18n.strings().wizardInstallFailedFmt, "message" to rawMsg)
            errorMessage = summary
            errorLogReport = buildFullErrorLogReport(
                summary = summary,
                throwable = t,
                sourceDesc = sourceDesc,
                freeGb = measuredFreeGb,
            )

            // Mirror the success finale cadence: freeze -> all text crimson red -> full-screen raw log
            launchPhase = WizardLaunchPhase.FROZEN_ERROR_WHITE
            frameTick++
            delay(FINALE_WHITE_FREEZE_MS)

            launchPhase = WizardLaunchPhase.FROZEN_ERROR_RED
            frameTick++
            delay(FINALE_ERROR_RED_HOLD_MS)

            launchPhase = WizardLaunchPhase.ERROR_LOG
        }
    }

    // High-FPS discrete Poisson ASCII spawner:
    // - Smoothly ramps speed on stage transitions (critically-damped 2nd-order tracker, never snaps)
    // - Early-stage pace stays unchanged; late-stage peak speed is doubled (~8.4 full flushes/sec)
    LaunchedEffect(launchPhase, runId) {
        if (launchPhase != WizardLaunchPhase.RUNNING) return@LaunchedEffect
        val rng = Random(System.nanoTime())
        var lastFrameNs = 0L
        var eventAccumulator = 0.0
        var displayProgress = smoothProgress.toDouble().coerceIn(0.0, 1.0)
        var progressVelocity = 0.0
        val rampOmega = 7.0 // Critically-damped short ramp (~0.55s settle, zero overshoot)

        while (launchPhase == WizardLaunchPhase.RUNNING) {
            withFrameNanos { frameNs ->
                if (lastFrameNs == 0L) {
                    lastFrameNs = frameNs
                    return@withFrameNanos
                }
                val dtSec = ((frameNs - lastFrameNs) / 1_000_000_000.0).coerceIn(0.0, 0.05)
                lastFrameNs = frameNs

                val targetP = smoothProgress.toDouble().coerceIn(0.0, 1.0)
                val diff = (targetP - displayProgress).coerceAtLeast(0.0)
                val accel = rampOmega * rampOmega * diff - 2.0 * rampOmega * progressVelocity
                progressVelocity = (progressVelocity + accel * dtSec).coerceAtLeast(0.0)
                displayProgress = (displayProgress + progressVelocity * dtSec).coerceIn(displayProgress, targetP)

                val p = displayProgress
                val cols = field.numCols.coerceAtLeast(32)
                val avgRows = ((field.upperRows + field.lowerRows) * 0.5).coerceAtLeast(12.0)
                // Base curve starts calm and sparse early, then surges steeply to the same peak
                val basePeakCharsPerSec = (2.0 * cols * avgRows * 4.2).coerceAtLeast(4_200.0)
                val basePeakEventsPerSec = basePeakCharsPerSec / 1.35 // Poisson(1.35) mean = 1.35
                val minEventsPerSec = 2.2
                val ratio = (basePeakEventsPerSec / minEventsPerSec).coerceAtLeast(20.0)
                val baseEventsPerSec = minEventsPerSec * ratio.pow(p.pow(1.45))
                val lateBoost = 1.0 + p.pow(2.8) // ~1.00 early -> 2.00 at completion
                val eventsPerSec = baseEventsPerSec * lateBoost

                eventAccumulator += eventsPerSec * dtSec
                val eventsToRun = eventAccumulator.toInt().coerceAtMost(1_800)
                if (eventsToRun > 0) {
                    eventAccumulator -= eventsToRun
                    var spawnedAny = false
                    for (e in 0 until eventsToRun) {
                        val count = samplePoissonCount(rng, 1.35)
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

    if (launchPhase == WizardLaunchPhase.ERROR_LOG) {
        BackHandler {
            launchPhase = WizardLaunchPhase.IDLE
        }
        RawErrorLogView(
            logText = errorLogReport,
        )
        return
    }

    val isErrorRedFlash = launchPhase == WizardLaunchPhase.FROZEN_ERROR_RED
    val boxTextColor = if (isErrorRedFlash) ErrorRed else PureWhite
    val statusTextColor = if (isErrorRedFlash) ErrorRed else StatusGray

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Layer 0: Symmetrical Upper & Lower Discrete ASCII Stream (underneath the π emblem)
        if (launchPhase != WizardLaunchPhase.IDLE) {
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
                val descent = asciiPaint.fontMetrics.descent
                asciiPaint.color = when (launchPhase) {
                    WizardLaunchPhase.FROZEN_EMERALD -> ASCII_EMERALD_ARGB
                    WizardLaunchPhase.FROZEN_ERROR_RED -> ASCII_ERROR_RED_ARGB
                    else -> ASCII_WHITE_ARGB
                }

                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    // Upper field: spawns at (boxesTopPx - gapPx) and pushes upward to screen top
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
                    // Lower field: spawns at (boxesBottomPx + gapPx) and pushes downward to screen bottom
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

        // Layer 1: Centered Monochrome Stack (Official π Emblem -> 4 Identical Boxes -> Tiny Gray Status)
        val controlsLocked = launchPhase != WizardLaunchPhase.IDLE
        val enter = entranceProgress.value

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 44.dp)
                .graphicsLayer {
                    alpha = enter
                    translationY = (1f - enter) * 14f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PiCodingAgentMark(modifier = Modifier.size(92.dp))

            Spacer(modifier = Modifier.height(40.dp))

            // Four identical full-width sharp-cornered boxes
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
                // Box 1: Address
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
                        text = s.wizardInitAddress,
                        color = boxTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (manifestUrlInput.isEmpty()) {
                            Text(
                                text = s.wizardInitAddressPlaceholder,
                                color = statusTextColor,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = manifestUrlInput,
                            onValueChange = { next ->
                                if (!controlsLocked) {
                                    manifestUrlInput = next
                                    selectedLocalUri = null
                                    selectedLocalName = null
                                    errorMessage = null
                                }
                            },
                            enabled = !controlsLocked,
                            singleLine = true,
                            cursorBrush = SolidColor(boxTextColor),
                            textStyle = TextStyle(
                                color = boxTextColor,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // Box 2: Import (opens Android SAF picker for local Rootfs archive)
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
                            safPicker.launch(arrayOf("*/*"))
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val importLabel = if (!selectedLocalName.isNullOrBlank()) {
                        "${s.wizardInitImport} · $selectedLocalName"
                    } else {
                        s.wizardInitImport
                    }
                    Text(
                        text = importLabel,
                        color = boxTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Box 3: Start (default WHITE bg + BLACK text; clicked -> BLACK bg + WHITE text)
                val startBg by animateColorAsState(
                    targetValue = if (launchPhase == WizardLaunchPhase.IDLE) PureWhite else PureBlack,
                    animationSpec = tween(durationMillis = 120),
                    label = "wizardStartBg",
                )
                val startFg by animateColorAsState(
                    targetValue = when {
                        isErrorRedFlash -> ErrorRed
                        launchPhase == WizardLaunchPhase.IDLE -> PureBlack
                        else -> PureWhite
                    },
                    animationSpec = tween(durationMillis = if (isErrorRedFlash) 0 else 120),
                    label = "wizardStartFg",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .background(startBg)
                        .border(
                            width = if (launchFlashActive) 2.dp else 1.dp,
                            color = PureWhite,
                        )
                        .clickable(
                            enabled = !controlsLocked,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            languageExpanded = false
                            val hasSource = selectedLocalUri != null ||
                                container.rootfsManager.isInstalled() ||
                                manifestUrlInput.trim().startsWith("http://") ||
                                manifestUrlInput.trim().startsWith("https://")
                            if (!hasSource) {
                                errorMessage = s.wizardInitSourceRequired
                            } else {
                                errorMessage = null
                                runId++
                            }
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (launchPhase == WizardLaunchPhase.IDLE) s.start else s.wizardInitStarting,
                        color = startFg,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // Box 4: Language (expands 7 languages with NO "Follow system" entry)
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
                        text = "${s.wizardInitLanguage} · ${currentLocale.nativeLabel}",
                        color = boxTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    Text(
                        text = if (languageExpanded) "−" else "+",
                        color = boxTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }

            // Expandable 7-language list (no "Follow system" option; system only picks initial default)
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
                    AppLocale.ordered.forEachIndexed { idx, loc ->
                        val isSelected = loc == currentLocale
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .background(PureBlack)
                                .clickable {
                                    AppI18n.setLanguageTag(loc.tag)
                                    languageExpanded = false
                                    scope.launch {
                                        container.preferencesStore.setLanguageTag(loc.tag)
                                    }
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
                        if (idx < AppLocale.ordered.lastIndex) {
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
                if (liveStatusLine.isNotEmpty()) {
                    AnimatedContent(
                        targetState = liveStatusLine,
                        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(90)) },
                        label = "wizardMiniStatus",
                    ) { line ->
                        val errCopy = errorMessage
                        Text(
                            text = line,
                            color = statusTextColor,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .background(PureBlack)
                                .then(
                                    if (!errCopy.isNullOrBlank()) {
                                        Modifier.clickable { copyErrorToClipboard(errCopy) }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 6.dp),
                        )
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

/**
 * Full-screen scrollable plain-text error log view styled like a browser rendering
 * `raw.githubusercontent.com` (`<pre>` monospace text directly on a clean canvas with
 * zero chrome/toolbars, native text selection, and system Back returning to the init page).
 */
@Composable
private fun RawErrorLogView(
    logText: String,
) {
    val verticalScroll = rememberScrollState()
    SelectionContainer(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
            .navigationBarsPadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(verticalScroll)
                .padding(8.dp),
        ) {
            Text(
                text = logText,
                color = PureBlack,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                softWrap = true,
            )
        }
    }
}
