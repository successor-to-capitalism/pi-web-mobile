// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Dual-path keep-alive helper (Path A zero-`su` default + Path B optional one-time `su`)
 * and persistent-root risk self-auditor (`su -c id` probe with tight timeout).
 */
package com.piwebmobile.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.fmt
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class RootAuditState {
    UNCHECKED,
    SAFE_NO_ROOT,
    PERSISTENT_ROOT_DETECTED,
}

data class RootAuditResult(
    val state: RootAuditState,
    val suBinaryFound: Boolean,
    val detail: String,
    val checkedAtMs: Long = System.currentTimeMillis(),
)

data class OneTimeRootApplyResult(
    val success: Boolean,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)

/**
 * Implements the dual-path keep-alive model (Path A default zero-su + Path B optional one-time su)
 * and persistent-root risk self-audit defined in the v2.0 blueprint.
 *
 * Security bottom line:
 * - Path A never invokes `su`.
 * - Path B runs only on explicit user action, applies ONLY persistent system settings
 *   (no oom_score_adj polling daemon), and immediately directs the user to revoke root.
 */
class KeepAliveHelper(
    context: Context,
    private val logStore: EngineLogStore,
) {
    private val appContext = context.applicationContext
    val packageName: String = appContext.packageName

    private val _rootAudit = MutableStateFlow(
        RootAuditResult(
            state = RootAuditState.UNCHECKED,
            suBinaryFound = findSuBinary() != null,
            detail = AppI18n.strings().auditUnchecked,
        ),
    )
    val rootAudit: StateFlow<RootAuditResult> = _rootAudit.asStateFlow()

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    fun createIgnoreBatteryOptimizationsIntent(): Intent {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return if (direct.resolveActivity(appContext.packageManager) != null) {
            direct
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createAppDetailsSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Path A copyable shell script (identical persistent commands to Path B).
     */
    fun buildPathAShellScript(): String = buildPersistentKeepAliveCommands().joinToString("\n")

    fun buildPersistentKeepAliveCommands(): List<String> = listOf(
        "device_config set_sync_disabled_for_tests persistent",
        "device_config put activity_manager max_phantom_processes 2147483647",
        "settings put global settings_enable_monitor_phantom_processes 0",
        "dumpsys deviceidle whitelist +$packageName",
        "cmd appops set $packageName RUN_IN_BACKGROUND allow",
        "cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        "cmd appops set $packageName WAKE_LOCK allow",
        "cmd appops set $packageName START_FOREGROUND allow",
        "cmd appops set $packageName SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS allow",
    )

    fun findSuBinary(): String? {
        val candidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/debug_ramdisk/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su",
        )
        return candidates.firstOrNull { path ->
            val f = File(path)
            f.exists() && f.canExecute()
        }
    }

    /**
     * Non-blocking persistent-root risk probe:
     * Executes `su -c id` with a tight timeout. If it returns `uid=0` without interaction,
     * the app still holds a permanent root grant and must warn the user to revoke it.
     */
    suspend fun auditPersistentRootGrant(): RootAuditResult = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        val suPath = findSuBinary()
        if (suPath == null) {
            val safe = RootAuditResult(
                state = RootAuditState.SAFE_NO_ROOT,
                suBinaryFound = false,
                detail = s.auditNoSuBinary,
            )
            _rootAudit.value = safe
            return@withContext safe
        }

        val result = try {
            val proc = ProcessBuilder(suPath, "-c", "id")
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(1_800L, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                RootAuditResult(
                    state = RootAuditState.SAFE_NO_ROOT,
                    suBinaryFound = true,
                    detail = s.auditTimeoutOrPrompt,
                )
            } else {
                val out = proc.inputStream.bufferedReader(StandardCharsets.UTF_8).readText().trim()
                val exit = proc.exitValue()
                if (exit == 0 && out.contains("uid=0")) {
                    logStore.appendHostLog("WARNING: Persistent Root grant detected ($out). Please revoke su for $packageName!")
                    RootAuditResult(
                        state = RootAuditState.PERSISTENT_ROOT_DETECTED,
                        suBinaryFound = true,
                        detail = fmt(s.auditPersistentDetectedFmt, "out" to out),
                    )
                } else {
                    RootAuditResult(
                        state = RootAuditState.SAFE_NO_ROOT,
                        suBinaryFound = true,
                        detail = fmt(s.auditDeniedFmt, "exit" to exit),
                    )
                }
            }
        } catch (e: Exception) {
            RootAuditResult(
                state = RootAuditState.SAFE_NO_ROOT,
                suBinaryFound = true,
                detail = fmt(s.auditUnavailableFmt, "reason" to (e.message ?: s.auditUnableToInvokeSu)),
            )
        }

        _rootAudit.value = result
        result
    }

    /**
     * Path B: Executes the persistent keep-alive commands ONCE via `su`.
     * Never spawns background polling or persistent daemons.
     */
    suspend fun applyOneTimeRootKeepAlive(): OneTimeRootApplyResult = withContext(Dispatchers.IO) {
        val suPath = findSuBinary() ?: "su"
        val script = buildPersistentKeepAliveCommands().joinToString("\n")
        logStore.appendHostLog("Path B: Executing one-time persistent keep-alive configuration via su...")

        try {
            val proc = ProcessBuilder(suPath, "-c", "sh")
                .start()
            proc.outputStream.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
                writer.write(script)
                writer.write("\nexit \$?\n")
                writer.flush()
            }

            val finished = proc.waitFor(20L, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@withContext OneTimeRootApplyResult(
                    success = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = AppI18n.strings().pathBTimeoutStderr,
                )
            }

            val stdout = proc.inputStream.bufferedReader(StandardCharsets.UTF_8).readText().trim()
            val stderr = proc.errorStream.bufferedReader(StandardCharsets.UTF_8).readText().trim()
            val exitCode = proc.exitValue()
            val ok = exitCode == 0

            logStore.appendHostLog("Path B finished (exit=$exitCode). Remind user to revoke Root immediately.")
            // Refresh audit state right after execution
            auditPersistentRootGrant()

            OneTimeRootApplyResult(
                success = ok,
                exitCode = exitCode,
                stdout = stdout,
                stderr = stderr,
            )
        } catch (e: Exception) {
            OneTimeRootApplyResult(
                success = false,
                exitCode = -1,
                stdout = "",
                stderr = e.message ?: e.javaClass.simpleName,
            )
        }
    }
}
