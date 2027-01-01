/**
 * Pure UI simulation state machine shared by all 5 geek-style initialization page demos.
 *
 * Demonstrates the fully automated first-run pipeline:
 * User only chooses language (optional) and supplies Rootfs (Online Pull or Local Archive).
 * Everything afterwards (verify -> extract -> auto-boot PRoot engine -> silent auth ->
 * auto-open local Pi-Web workspace) runs automatically without manual start/enter buttons.
 */
package com.piwebmobile.wizarddemo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

enum class WizardSourceMode {
    ONLINE,
    LOCAL_ARCHIVE,
}

enum class WizardAutoStage(val index: Int, val code: String, val labelZh: String, val labelEn: String) {
    IDLE(0, "WAIT_INPUT", "等待选择 Rootfs 来源", "AWAITING ROOTFS SOURCE"),
    ACQUIRING(1, "FETCH_ROOTFS", "拉取 / 读取 Rootfs 镜像", "ACQUIRING ROOTFS IMAGE"),
    VERIFYING(2, "SHA256_CHECK", "校验 SHA-256 完整性", "VERIFYING SHA-256 DIGEST"),
    EXTRACTING(3, "PROOT_UNPACK", "解包 Debian Bookworm Rootfs", "UNPACKING PROOT ROOTFS"),
    BOOTING_ENGINE(4, "AUTO_ENGINE", "自动启动 PRoot + Pi-Web 引擎", "AUTO-BOOTING PI-WEB ENGINE"),
    AUTHENTICATING(5, "SILENT_AUTH", "自动完成本地无感 Cookie 鉴权", "SILENT LOOPBACK AUTH"),
    HANDOFF(6, "AUTO_OPEN_WEB", "自动进入本地工作区 http://127.0.0.1:30141", "AUTO-OPENING WORKSPACE"),
    COMPLETED(7, "READY_LIVE", "初始化与自动启动已全部完成（演示态）", "AUTOMATED BOOT COMPLETE (DEMO)"),
}

data class DemoLanguageOption(
    val code: String,
    val label: String,
)

val DEMO_LANGUAGES = listOf(
    DemoLanguageOption("auto", "AUTO"),
    DemoLanguageOption("zh-CN", "简中"),
    DemoLanguageOption("zh-TW", "繁中"),
    DemoLanguageOption("en", "EN"),
    DemoLanguageOption("ko", "한국어"),
    DemoLanguageOption("ru", "RU"),
    DemoLanguageOption("ar", "AR"),
    DemoLanguageOption("fr", "FR"),
)

@Stable
class WizardDemoController {
    var selectedLang by mutableStateOf("zh-CN")
    var manifestUrl by mutableStateOf(
        "https://github.com/successor-to-capitalism/pi-web-mobile/releases/latest/download/manifest.json",
    )
    var sourceMode by mutableStateOf(WizardSourceMode.ONLINE)
    var stage by mutableStateOf(WizardAutoStage.IDLE)
    var overallProgress by mutableFloatStateOf(0f)
    var stageProgress by mutableFloatStateOf(0f)
    var speedLabel by mutableStateOf("0.0 MB/s")
    var downloadedMb by mutableFloatStateOf(0f)
    val totalMb: Float = 148.6f
    var elapsedSec by mutableFloatStateOf(0f)
    var runToken by mutableIntStateOf(0)
    var activeHashPreview by mutableStateOf("e3b0c44298fc1c14...9b8a77f1")
    val logs = mutableStateListOf<String>()

    val isRunning: Boolean
        get() = stage != WizardAutoStage.IDLE && stage != WizardAutoStage.COMPLETED

    val isCompleted: Boolean
        get() = stage == WizardAutoStage.COMPLETED

    init {
        seedInitialLogs()
    }

    fun startOnlinePull() {
        if (isRunning) return
        sourceMode = WizardSourceMode.ONLINE
        resetForRun()
        runToken++
    }

    fun startLocalImport() {
        if (isRunning) return
        sourceMode = WizardSourceMode.LOCAL_ARCHIVE
        resetForRun()
        runToken++
    }

    fun resetToIdle() {
        stage = WizardAutoStage.IDLE
        overallProgress = 0f
        stageProgress = 0f
        speedLabel = "0.0 MB/s"
        downloadedMb = 0f
        elapsedSec = 0f
        logs.clear()
        seedInitialLogs()
    }

    private fun resetForRun() {
        logs.clear()
        overallProgress = 0.02f
        stageProgress = 0f
        downloadedMb = 0f
        elapsedSec = 0f
        stage = WizardAutoStage.ACQUIRING
    }

    private fun seedInitialLogs() {
        logs.add("[init] abi=arm64-v8a ok · free_storage=42.84 GB · seccomp=probe_ready")
        logs.add("[init] rootfs=not_installed · auto_boot=ENABLED · auto_open_web=ENABLED")
        logs.add("[init] select online manifest or local .tar.zst/.tar.gz to begin")
    }
}

@Composable
fun rememberWizardDemoController(): WizardDemoController {
    val controller = remember { WizardDemoController() }

    LaunchedEffect(controller.runToken) {
        if (controller.runToken == 0) return@LaunchedEffect

        val isOnline = controller.sourceMode == WizardSourceMode.ONLINE
        val startMs = System.currentTimeMillis()
        fun tickElapsed() {
            controller.elapsedSec = (System.currentTimeMillis() - startMs) / 1000f
        }

        // Stage 1: Acquire (Online pull or Local SAF stream)
        controller.stage = WizardAutoStage.ACQUIRING
        if (isOnline) {
            controller.logs.add("[net] GET manifest.json -> rootfs-arm64.tar.zst (148.6 MB)")
            controller.logs.add("[net] stream connected · zstd level-15 archive")
        } else {
            controller.logs.add("[saf] opened content://downloads/pi-web-rootfs-arm64.tar.zst")
            controller.logs.add("[saf] staging archive into private pdn cache (0-copy pipe)")
        }
        val acquireSteps = 22
        for (i in 1..acquireSteps) {
            val f = i / acquireSteps.toFloat()
            controller.stageProgress = f
            controller.overallProgress = 0.02f + f * 0.34f
            controller.downloadedMb = controller.totalMb * f
            val mbps = if (isOnline) 18.4f + (i % 5) * 2.1f else 92.0f + (i % 4) * 6.5f
            controller.speedLabel = "%.1f MB/s".format(mbps)
            tickElapsed()
            delay(85L)
        }
        controller.logs.add(
            if (isOnline) "[net] download complete (148.6 / 148.6 MB)" else "[saf] archive staged cleanly",
        )

        // Stage 2: Verify SHA-256
        controller.stage = WizardAutoStage.VERIFYING
        controller.speedLabel = "SHA-256"
        controller.logs.add("[chk] computing native C SHA-256 checksum...")
        val hashFrames = listOf(
            "7a9f21c840e3b719...44c19a02",
            "4c08d31f92a7e560...81be09d4",
            "b83e60149c2df812...37fa10ce",
            "9f42a7c10e84b395...d6e820f4",
        )
        for (i in 1..8) {
            controller.stageProgress = i / 8f
            controller.overallProgress = 0.36f + (i / 8f) * 0.12f
            controller.activeHashPreview = hashFrames[i % hashFrames.size]
            tickElapsed()
            delay(95L)
        }
        controller.activeHashPreview = "9f42a7c10e84b395...d6e820f4"
        controller.logs.add("[chk] digest MATCH -> 9f42a7c1...d6e820f4")

        // Stage 3: Extract PRoot Rootfs
        controller.stage = WizardAutoStage.EXTRACTING
        controller.speedLabel = "ZSTD -> EXT4"
        controller.logs.add("[pdn] pdn restore debian-pi (preserving POSIX links & .l2s)")
        val unpackMilestones = listOf(
            3 to "[pdn] unpacked /usr/local/bin/node v22.24.0 (arm64)",
            7 to "[pdn] unpacked @agegr/pi-web + bundled pi-coding-agent",
            11 to "[pdn] patched /etc/resolv.conf, /tmp 01777, /var/cache/node-compile-cache",
            15 to "[pdn] mounted private binds: /workspace & /root/.pi/agent",
        )
        val extractSteps = 16
        for (i in 1..extractSteps) {
            controller.stageProgress = i / extractSteps.toFloat()
            controller.overallProgress = 0.48f + (i / extractSteps.toFloat()) * 0.24f
            unpackMilestones.firstOrNull { it.first == i }?.let { controller.logs.add(it.second) }
            tickElapsed()
            delay(95L)
        }

        // Stage 4: Auto-boot PRoot + Pi-Web engine
        controller.stage = WizardAutoStage.BOOTING_ENGINE
        controller.speedLabel = "SECCOMP ON"
        controller.logs.add("[eng] auto-starting EngineService (foreground specialUse)...")
        controller.logs.add("[eng] seccomp=ON(stacked) · mode=direct-next+bundle · 127.0.0.1:30141")
        val bootSteps = 12
        for (i in 1..bootSteps) {
            controller.stageProgress = i / bootSteps.toFloat()
            controller.overallProgress = 0.72f + (i / bootSteps.toFloat()) * 0.16f
            if (i == 6) controller.logs.add("[pty] ▲ Next.js 16.5.1 · Local: http://127.0.0.1:30141")
            if (i == 11) controller.logs.add("[pty] ✓ Ready in 1.64s · /api/web-auth probe OK")
            tickElapsed()
            delay(95L)
        }

        // Stage 5: Silent Cookie Auth
        controller.stage = WizardAutoStage.AUTHENTICATING
        controller.speedLabel = "HTTPONLY"
        controller.logs.add("[web] GeckoRuntime prewarmed · pi-auth + violentmonkey v2.50.0 ready")
        controller.logs.add("[web] POST /api/web-auth -> injected pi_web_session_http (26ms)")
        for (i in 1..6) {
            controller.stageProgress = i / 6f
            controller.overallProgress = 0.88f + (i / 6f) * 0.08f
            tickElapsed()
            delay(90L)
        }

        // Stage 6: Auto-open Workspace
        controller.stage = WizardAutoStage.HANDOFF
        controller.speedLabel = "READY"
        controller.logs.add("[nav] auto-transitioning to http://127.0.0.1:30141/ ...")
        for (i in 1..4) {
            controller.stageProgress = i / 4f
            controller.overallProgress = 0.96f + (i / 4f) * 0.04f
            tickElapsed()
            delay(110L)
        }

        controller.stage = WizardAutoStage.COMPLETED
        controller.overallProgress = 1f
        controller.stageProgress = 1f
        controller.logs.add("[done] simulation finished — tap REPLAY to preview again")
        tickElapsed()
    }

    return controller
}
