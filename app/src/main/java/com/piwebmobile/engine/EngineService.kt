// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Independent ForegroundService (`specialUse`) hosting the PRoot + Pi-Web Node.js server.
 *
 * Key responsibilities:
 * - Spawns `/usr/local/bin/pi-mobile-boot.sh` in its own PTY session/process group via [PdnTerminalSession].
 * - Triggers instant `/api/web-auth` Basic Auth probing the moment Next.js prints `"Ready"` on PTY
 *   (falling back to adaptive fast polling during cold boot and 5s Watchdog + 1s crash checks once running).
 * - Avoids scanning `/proc` or blocking on unauthenticated rejection check during cold boot.
 * - Tears down the entire process group via `kill(-pgid, SIGTERM)` -> fast wait -> `SIGKILL`.
 */
package com.piwebmobile.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.piwebmobile.BuildConfig
import com.piwebmobile.MainActivity
import com.piwebmobile.app.PiWebMobileApp
import com.piwebmobile.i18n.AppI18n
import id.or.oo.pr.engine.PdnTerminalSession
import java.io.File
import java.net.Proxy
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
private data class WebAuthStatusResponse(
    val enabled: Boolean = false,
    val authenticated: Boolean = false,
)

class EngineService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    // Loopback health checks must bypass any user-configured HTTP_PROXY
    private val loopbackClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS) // Increased for cold boot
        .build()

    // Subsequent watchdog checks use a tighter timeout
    private val watchdogClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    private val container get() = (application as PiWebMobileApp).container

    @Volatile
    private var activeSession: PdnTerminalSession? = null

    @Volatile
    private var intentionalStop = false

    @Volatile
    private var everBecameRunningInBoot = false

    @Volatile
    private var readyLineLoggedInBoot = false

    @Volatile
    private var processStartNanos = 0L

    private val readySignalChannel = Channel<Unit>(Channel.CONFLATED)

    private var logPumpJob: Job? = null
    private var watchdogJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var restartCount = 0
    private var processStartEpochMs = 0L
    private var lastMemorySampleMs = 0L
    private var cachedMemoryMb: Int? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        ensureForeground(EngineStateHolder.status.value)

        when (action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    stopEngineLocked(stopServiceAfter = true)
                }
            }

            ACTION_RESTART -> {
                serviceScope.launch {
                    lifecycleMutex.withLock {
                        intentionalStop = true
                        stopProcessLocked(gracePeriodMs = 900L)
                        intentionalStop = false
                        container.logStore.resetTimer()
                        startProcessLocked(isRecovery = false)
                    }
                }
            }

            ACTION_PROBE_NOW -> {
                serviceScope.launch {
                    runSingleDiagnosticProbe()
                }
            }

            else -> {
                serviceScope.launch {
                    lifecycleMutex.withLock {
                        intentionalStop = false
                        if (activeSession == null || activeSession?.isClosed == true) {
                            startProcessLocked(isRecovery = false)
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        intentionalStop = true
        watchdogJob?.cancel()
        logPumpJob?.cancel()
        activeSession?.let { container.prootRuntime.terminateProcessGroup(it, gracePeriodMs = 900L) }
        activeSession = null
        releaseWakeLock()
        EngineStateHolder.set(EngineStatus(phase = EnginePhase.STOPPED, detail = "Service stopped"))
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun stopEngineLocked(stopServiceAfter: Boolean) {
        lifecycleMutex.withLock {
            intentionalStop = true
            watchdogJob?.cancel()
            watchdogJob = null
            stopProcessLocked(gracePeriodMs = 1_500L)
            releaseWakeLock()
            EngineStateHolder.set(
                EngineStatus(
                    phase = EnginePhase.STOPPED,
                    restartCount = restartCount,
                    detail = "Stopped by user",
                ),
            )
            updateNotification(EngineStateHolder.status.value)
            if (stopServiceAfter) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun startProcessLocked(isRecovery: Boolean) {
        val runtime = container.prootRuntime
        if (!runtime.isRootfsInstalled()) {
            val status = EngineStatus(
                phase = EnginePhase.ERROR,
                detail = "Rootfs not installed",
            )
            EngineStateHolder.set(status)
            updateNotification(status)
            container.logStore.appendHostLog("Cannot start engine: Rootfs is not installed.")
            return
        }

        val settings = container.preferencesStore.currentSettings()
        if (settings.keepWakeLock) {
            acquireWakeLock()
        } else {
            releaseWakeLock()
        }

        val secret = container.authSecretManager.getOrCreateSecret()
        val extraEnv = settings.proxy.toEnvironmentMap()

        val phase = if (isRecovery) EnginePhase.RECOVERING else EnginePhase.STARTING
        EngineStateHolder.update {
            it.copy(
                phase = phase,
                restartCount = restartCount,
                lastAuthProbeOk = false,
                detail = if (isRecovery) "Recovering Pi-Web server..." else "Starting Pi-Web server...",
            )
        }
        updateNotification(EngineStateHolder.status.value)

        try {
            // Reset relative log timer for each fresh boot/restart (unless MainActivity just reset it)
            container.logStore.resetTimer(onlyIfOlderThanMs = if (isRecovery) 0L else 5_000L)
            val buildStartNanos = System.nanoTime()
            val builder = runtime.buildPiWebServerProcess(
                piWebPassword = secret,
                extraEnv = extraEnv,
            )
            val prepareMs = (System.nanoTime() - buildStartNanos) / 1_000_000L
            val session = PdnTerminalSession.start(builder, 40, 120)
            activeSession = session
            processStartNanos = System.nanoTime()
            processStartEpochMs = System.currentTimeMillis()
            everBecameRunningInBoot = false
            readyLineLoggedInBoot = false
            cachedMemoryMb = null
            lastMemorySampleMs = 0L
            while (readySignalChannel.tryReceive().isSuccess) { /* drain stale signal */ }

            container.logStore.appendHostLog(
                "Pi-Web container started (pgid=${session.pid}, prep=${EngineLogStore.formatDuration(prepareMs)}, " +
                    "${runtime.seccompDebugStatus()}, mode=${runtime.bootModeDebugLabel()}, " +
                    "loopback=${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT})"
            )

            EngineStateHolder.update {
                it.copy(
                    phase = phase,
                    pid = session.pid,
                    detail = "Waiting for /api/web-auth readiness...",
                )
            }
            updateNotification(EngineStateHolder.status.value)

            startLogPump(session)
            startWatchdog()
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            container.logStore.appendHostLog("Failed to spawn Pi-Web container: $msg")
            val status = EngineStatus(
                phase = EnginePhase.ERROR,
                restartCount = restartCount,
                detail = "Spawn failed: $msg",
            )
            EngineStateHolder.set(status)
            updateNotification(status)
        }
    }

    private fun stopProcessLocked(gracePeriodMs: Long = 1_000L) {
        logPumpJob?.cancel()
        logPumpJob = null
        val session = activeSession
        activeSession = null
        if (session != null) {
            container.logStore.appendHostLog("Stopping Pi-Web process group (pgid=${session.pid})...")
            container.prootRuntime.terminateProcessGroup(session, gracePeriodMs = gracePeriodMs)
            container.logStore.appendHostLog("Process group ${session.pid} terminated cleanly.")
        }
    }

    private fun startLogPump(session: PdnTerminalSession) {
        logPumpJob?.cancel()
        logPumpJob = serviceScope.launch {
            val buf = ByteArray(8192)
            while (isActive && !session.isClosed) {
                val n = try {
                    session.read(buf)
                } catch (_: Throwable) {
                    break
                }
                when {
                    n > 0 -> {
                        val chunk = buf.copyOf(n)
                        container.logStore.appendRaw(chunk)
                        if (!everBecameRunningInBoot) {
                            val text = String(chunk, StandardCharsets.UTF_8)
                            if (text.contains("Ready") || text.contains("127.0.0.1:30141")) {
                                if (!readyLineLoggedInBoot) {
                                    readyLineLoggedInBoot = true
                                    val bootMs = (System.nanoTime() - processStartNanos) / 1_000_000L
                                    container.logStore.appendHostLog("PTY printed Ready (boot=+${EngineLogStore.formatDuration(bootMs)})")
                                }
                                readySignalChannel.trySend(Unit)
                            }
                        }
                    }

                    n < 0 -> break
                    else -> {
                        if (runCatching { session.poll() }.getOrNull() != null) break
                        delay(20L)
                    }
                }
            }
        }
    }

    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            var consecutiveProbeFailures = 0
            var asyncUnauthCheckStarted = false

            while (isActive && !intentionalStop) {
                val session = activeSession
                val exited = session == null || session.isClosed ||
                    runCatching { session.poll() }.getOrNull() != null

                if (exited) {
                    if (!intentionalStop) {
                        // If a seccomp-enabled process died before ever becoming ready, fall back safely
                        if (!everBecameRunningInBoot && container.prootRuntime.isSeccompEnabled()) {
                            container.logStore.appendHostLog(
                                "Pi-Web exited before readiness under seccomp; switching to PROOT_NO_SECCOMP=1 fallback."
                            )
                            container.prootRuntime.markSeccompFallbackRequired()
                        } else {
                            container.logStore.appendHostLog("Watchdog detected Pi-Web process exit; restarting...")
                        }
                        recoverEngine()
                        consecutiveProbeFailures = 0
                        asyncUnauthCheckStarted = false
                    }
                    delay(WATCHDOG_INTERVAL_MS)
                    continue
                }

                val authOk = probeWebAuthWithBasicAuth(isColdBoot = !everBecameRunningInBoot)
                val nowMs = System.currentTimeMillis()

                if (authOk) {
                    consecutiveProbeFailures = 0
                    val justBecameRunning = !everBecameRunningInBoot
                    everBecameRunningInBoot = true

                    if (justBecameRunning) {
                        val bootMs = (System.nanoTime() - processStartNanos) / 1_000_000L
                        container.logStore.appendHostLog(
                            "Engine RUNNING /api/web-auth ok (boot=+${EngineLogStore.formatDuration(bootMs)}, ${container.prootRuntime.seccompDebugStatus()})"
                        )
                    }

                    // Only sample /proc memory after server is up (every 15s) to avoid boot CPU contention
                    if (!justBecameRunning && nowMs - lastMemorySampleMs >= MEMORY_SAMPLE_INTERVAL_MS) {
                        cachedMemoryMb = session?.pid?.let { readProcessGroupMemoryMb(it) }
                        lastMemorySampleMs = nowMs
                    }

                    val currentUnauth = EngineStateHolder.status.value.unauthenticatedRejectedOk
                    val status = EngineStatus(
                        phase = EnginePhase.RUNNING,
                        pid = session?.pid,
                        memoryMb = cachedMemoryMb,
                        restartCount = restartCount,
                        lastAuthProbeOk = true,
                        unauthenticatedRejectedOk = currentUnauth,
                        detail = "Running on ${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT}",
                    )
                    EngineStateHolder.set(status)
                    updateNotification(status)

                    // Run unauthenticated-rejection check asynchronously so RUNNING state never stalls
                    if (currentUnauth == null && !asyncUnauthCheckStarted) {
                        asyncUnauthCheckStarted = true
                        serviceScope.launch {
                            val rejected = probeUnauthenticatedRejected()
                            if (rejected != null) {
                                EngineStateHolder.update { it.copy(unauthenticatedRejectedOk = rejected) }
                            }
                        }
                    }
                } else {
                    val elapsedSinceStart = nowMs - processStartEpochMs
                    if (elapsedSinceStart < COLD_START_GRACE_MS) {
                        EngineStateHolder.update {
                            it.copy(
                                pid = session?.pid,
                                memoryMb = null,
                                lastAuthProbeOk = false,
                                detail = "Booting Pi-Web (${elapsedSinceStart / 1000}s)...",
                            )
                        }
                        updateNotification(EngineStateHolder.status.value)
                    } else {
                        consecutiveProbeFailures++
                        container.logStore.appendHostLog(
                            "Watchdog Basic Auth probe failed ($consecutiveProbeFailures/$MAX_CONSECUTIVE_PROBE_FAILURES)"
                        )
                        if (consecutiveProbeFailures >= MAX_CONSECUTIVE_PROBE_FAILURES && !intentionalStop) {
                            if (!everBecameRunningInBoot && container.prootRuntime.isSeccompEnabled()) {
                                container.prootRuntime.markSeccompFallbackRequired()
                            }
                            recoverEngine()
                            consecutiveProbeFailures = 0
                            asyncUnauthCheckStarted = false
                        }
                    }
                }

                // Booting: wait on PTY "Ready" signal with adaptive short polling for instant wakeup;
                // Running: 5s Watchdog interval with 1s crash checks.
                val isBooting = EngineStateHolder.status.value.phase != EnginePhase.RUNNING
                if (isBooting) {
                    val elapsed = System.currentTimeMillis() - processStartEpochMs
                    val waitMs = when {
                        elapsed < 4_000L -> 250L
                        elapsed < 15_000L -> 500L
                        else -> 1_000L
                    }
                    val signaled = withTimeoutOrNull(waitMs) { readySignalChannel.receive() }
                    if (signaled != null) {
                        delay(40L) // Brief moment for listening socket accept() after stdout Ready line
                    }
                } else {
                    for (tick in 0 until 5) {
                        if (!isActive || intentionalStop) break
                        delay(1_000L)
                        val s = activeSession
                        if (s == null || s.isClosed || runCatching { s.poll() }.getOrNull() != null) {
                            break
                        }
                    }
                }
            }
        }
    }

    private suspend fun recoverEngine() {
        lifecycleMutex.withLock {
            if (intentionalStop) return
            restartCount++
            stopProcessLocked(gracePeriodMs = 900L)
            val backoffMs = minOf(1_000L * restartCount, 3_000L)
            if (restartCount > 1) delay(backoffMs)
            startProcessLocked(isRecovery = true)
        }
    }

    private suspend fun runSingleDiagnosticProbe() {
        val authOk = probeWebAuthWithBasicAuth(isColdBoot = false)
        val unauthRejected = probeUnauthenticatedRejected()
        EngineStateHolder.update {
            it.copy(
                lastAuthProbeOk = authOk,
                unauthenticatedRejectedOk = unauthRejected,
            )
        }
        container.logStore.appendHostLog(
            "Auth diagnostic: basicAuthOk=$authOk, unauthRejected=$unauthRejected"
        )
    }

    private fun probeWebAuthWithBasicAuth(isColdBoot: Boolean): Boolean {
        val header = container.authSecretManager.basicAuthHeaderValue()
        val request = Request.Builder()
            .url(WEB_AUTH_URL)
            .header("Authorization", header)
            .get()
            .build()
        val client = if (isColdBoot) loopbackClient else watchdogClient
        return runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body.string()
                if (body.isBlank()) return@use false
                val parsed = json.decodeFromString<WebAuthStatusResponse>(body)
                parsed.enabled && parsed.authenticated
            }
        }.getOrDefault(false)
    }

    private fun probeUnauthenticatedRejected(): Boolean? {
        val request = Request.Builder()
            .url(WEB_AUTH_URL)
            .get()
            .build()
        return runCatching {
            watchdogClient.newCall(request).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) return@use true
                if (!resp.isSuccessful) return@use null
                val body = resp.body.string()
                if (body.isBlank()) return@use null
                val parsed = json.decodeFromString<WebAuthStatusResponse>(body)
                parsed.enabled && !parsed.authenticated
            }
        }.getOrNull()
    }

    private fun readProcessGroupMemoryMb(leaderPid: Int): Int? {
        var totalKb = 0L
        val procDir = File("/proc")
        val entries = procDir.listFiles() ?: return null
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            val statText = runCatching { File(entry, "stat").readText() }.getOrNull() ?: continue
            val rparen = statText.lastIndexOf(')')
            if (rparen <= 0 || rparen + 2 >= statText.length) continue
            val fields = statText.substring(rparen + 2).trim().split(' ')
            val pgrp = fields.getOrNull(2)?.toIntOrNull() ?: continue
            if (pid == leaderPid || pgrp == leaderPid) {
                val statusLines = runCatching { File(entry, "status").readLines() }.getOrNull() ?: continue
                val rssLine = statusLines.firstOrNull { it.startsWith("VmRSS:") } ?: continue
                val kb = rssLine.removePrefix("VmRSS:").trim().substringBefore(' ').toLongOrNull() ?: 0L
                totalKb += kb
            }
        }
        return if (totalKb > 0) (totalKb / 1024L).toInt() else null
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:EngineWakeLock").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Pi-Web Local Engine",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Persistent status and quick controls for the local Pi-Web container"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureForeground(status: EngineStatus) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(status: EngineStatus) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotification(status: EngineStatus): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val restartIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, EngineService::class.java).setAction(ACTION_RESTART),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, EngineService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val strings = AppI18n.strings()
        val title = when (status.phase) {
            EnginePhase.RUNNING -> strings.notifRunning
            EnginePhase.STARTING -> strings.notifStarting
            EnginePhase.RECOVERING -> strings.notifRecovering
            EnginePhase.ERROR -> strings.notifError
            EnginePhase.STOPPED -> strings.notifStopped
        }

        val memSuffix = status.memoryMb?.let { " · ${it} MB" }.orEmpty()
        val pidSuffix = status.pid?.let { " · PID $it" }.orEmpty()

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText("${status.detail}$memSuffix$pidSuffix")
            .setContentIntent(openIntent)
            .setOngoing(status.phase != EnginePhase.STOPPED)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_rotate, strings.notifActionRestart, restartIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, strings.notifActionStop, stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.piwebmobile.engine.ACTION_START"
        const val ACTION_STOP = "com.piwebmobile.engine.ACTION_STOP"
        const val ACTION_RESTART = "com.piwebmobile.engine.ACTION_RESTART"
        const val ACTION_PROBE_NOW = "com.piwebmobile.engine.ACTION_PROBE_NOW"

        private const val NOTIFICATION_CHANNEL_ID = "pi_web_engine_channel"
        private const val NOTIFICATION_ID = 30141
        private const val WATCHDOG_INTERVAL_MS = 5_000L
        private const val MEMORY_SAMPLE_INTERVAL_MS = 15_000L
        private const val COLD_START_GRACE_MS = 120_000L
        private const val MAX_CONSECUTIVE_PROBE_FAILURES = 6

        private val WEB_AUTH_URL =
            "http://${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT}/api/web-auth"

        fun start(context: Context) {
            val intent = Intent(context, EngineService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun restart(context: Context) {
            val intent = Intent(context, EngineService::class.java).setAction(ACTION_RESTART)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, EngineService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun probeNow(context: Context) {
            val intent = Intent(context, EngineService::class.java).setAction(ACTION_PROBE_NOW)
            context.startService(intent)
        }
    }
}
