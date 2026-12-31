/**
 * Pure-PRoot wrapper around `io.github.emerladd:pdn-engine:1.3.0` (no `chdn` / no `chroot`).
 *
 * Key responsibilities:
 * - Binds `/workspace` -> `filesDir/workspace` and `/root/.pi/agent` -> `filesDir/pi-agent`.
 * - Probes seccomp BPF acceleration once (`seccompWorks`) and falls back to `PROOT_NO_SECCOMP=1`
 *   only when the device kernel fails/stalls; enforces `UV_USE_IO_URING=0` for Node 22 stability.
 * - Injects `PI_WEB_PASSWORD` exclusively via process env (never `--env` CLI args).
 */
package com.piwebmobile.engine

import android.content.Context
import id.or.oo.pr.engine.PdnBind
import id.or.oo.pr.engine.PdnConfiguration
import id.or.oo.pr.engine.PdnListener
import id.or.oo.pr.engine.PdnOperations
import id.or.oo.pr.engine.PdnResult
import id.or.oo.pr.engine.PdnRuntime
import id.or.oo.pr.engine.PdnTerminal
import id.or.oo.pr.engine.PdnTerminalSession
import id.or.oo.pr.engine.PdnTerminalStatus
import id.or.oo.pr.engine.ProotHost
import id.or.oo.pr.engine.PtyNative
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import org.json.JSONObject

data class SmokeTestResult(
    val success: Boolean,
    val nodeVersion: String,
    val piWebVersion: String,
    val rawOutput: String,
    val errorMessage: String? = null,
    val timedOut: Boolean = false,
)

private data class PtyExecResult(
    val status: PdnTerminalStatus?,
    val output: String,
    val timedOut: Boolean,
    val error: String? = null,
) {
    val isSuccess: Boolean
        get() = !timedOut && error == null && status?.isSuccess == true
}

/**
 * Pure-PRoot wrapper around io.github.emerladd:pdn-engine:1.3.0 (no chroot / no root).
 *
 * Mounts:
 * - /workspace       -> filesDir/workspace
 * - /root/.pi/agent  -> filesDir/pi-agent
 *
 * Security rule:
 * - PI_WEB_PASSWORD and proxy env vars are ALWAYS injected via ProcessBuilder.environment(),
 *   NEVER via PdnConfiguration.environment (--env CLI args), preventing /proc/<pid>/cmdline leaks.
 */
class PdnProotRuntime(
    context: Context,
    val rootfsBaseDir: File,
    val workspaceDir: File,
    val piAgentDir: File,
    val cacheDir: File,
) {
    private val appContext = context.applicationContext

    private val prootHost: ProotHost = object : ProotHost {
        override val nativeLibDir: File = File(appContext.applicationInfo.nativeLibraryDir)
        override val prefixDir: File = File(appContext.filesDir, "pdn-prefix")
        override val homeDir: File = File(appContext.filesDir, "pdn-home")
        override val packageName: String = appContext.packageName
        override val cacheDir: File = this@PdnProotRuntime.cacheDir
    }

    val defaultRootfsDir: File
        get() = File(rootfsBaseDir, ROOTFS_INSTANCE_NAME)

    val pdnRuntime: PdnRuntime = PdnRuntime(
        host = prootHost,
        rootfsDir = rootfsBaseDir,
        projectDir = workspaceDir,
        configuration = defaultConfiguration(),
    )

    val operations: PdnOperations = PdnOperations(pdnRuntime)
    val terminal: PdnTerminal = PdnTerminal(pdnRuntime)

    fun ensureHostDirectories() {
        listOf(
            prootHost.prefixDir,
            prootHost.homeDir,
            cacheDir,
            rootfsBaseDir,
            workspaceDir,
            piAgentDir,
        ).forEach { dir ->
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw IOException("Failed to create host directory: ${dir.absolutePath}")
            }
        }
    }

    fun isRootfsInstalled(instanceName: String = ROOTFS_INSTANCE_NAME): Boolean {
        val dir = File(rootfsBaseDir, instanceName)
        return dir.isDirectory &&
            File(dir, "usr/local/bin/pi-mobile-boot.sh").isFile &&
            File(dir, "usr/local/bin/node").isFile
    }

    /**
     * Reads the installed `@agegr/pi-web` package version directly from the rootfs filesystem
     * without spawning a PRoot process.
     */
    fun readInstalledPiWebVersion(instanceName: String = ROOTFS_INSTANCE_NAME): String {
        val pkgJson = File(
            rootfsBaseDir,
            "$instanceName/usr/local/lib/node_modules/@agegr/pi-web/package.json",
        )
        if (!pkgJson.isFile) return ""
        return runCatching {
            JSONObject(pkgJson.readText(StandardCharsets.UTF_8)).optString("version", "").trim()
        }.getOrDefault("")
    }

    /**
     * Reads the installed Node.js version directly from `usr/local/include/node/node_version.h`
     * on disk without spawning a PRoot process.
     */
    fun readInstalledNodeVersion(instanceName: String = ROOTFS_INSTANCE_NAME): String {
        val header = File(rootfsBaseDir, "$instanceName/usr/local/include/node/node_version.h")
        if (!header.isFile) return ""
        return runCatching {
            val text = header.readText(StandardCharsets.UTF_8)
            val major = NODE_MAJOR_REGEX.find(text)?.groupValues?.getOrNull(1) ?: return@runCatching ""
            val minor = NODE_MINOR_REGEX.find(text)?.groupValues?.getOrNull(1) ?: return@runCatching ""
            val patch = NODE_PATCH_REGEX.find(text)?.groupValues?.getOrNull(1) ?: return@runCatching ""
            "v$major.$minor.$patch"
        }.getOrDefault("")
    }

    fun ensureGuestNetworkFiles(instanceName: String = ROOTFS_INSTANCE_NAME) {
        val root = File(rootfsBaseDir, instanceName)
        val etcDir = File(root, "etc")
        if (!etcDir.isDirectory) etcDir.mkdirs()

        val resolvConf = File(etcDir, "resolv.conf")
        val needsResolv = !resolvConf.isFile || resolvConf.length() == 0L ||
            runCatching { !resolvConf.readText().contains("nameserver") }.getOrDefault(true)
        if (needsResolv) {
            if (resolvConf.exists()) resolvConf.delete()
            resolvConf.writeText(
                "nameserver 1.1.1.1\nnameserver 8.8.8.8\n",
                StandardCharsets.UTF_8,
            )
        }

        val hostsFile = File(etcDir, "hosts")
        val needsHosts = !hostsFile.isFile || hostsFile.length() == 0L ||
            runCatching { !hostsFile.readText().contains("127.0.0.1") }.getOrDefault(true)
        if (needsHosts) {
            hostsFile.writeText(
                "127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n",
                StandardCharsets.UTF_8,
            )
        }
    }

    /**
     * Builds the ProcessBuilder to launch `/usr/local/bin/pi-mobile-boot.sh` inside PRoot.
     * Sensitive secrets (PI_WEB_PASSWORD) and optional proxy vars are passed exclusively via
     * process environment variables (inherited by PRoot and guest), never on argv.
     */
    fun buildPiWebServerProcess(
        piWebPassword: String,
        extraEnv: Map<String, String> = emptyMap(),
        instanceName: String = ROOTFS_INSTANCE_NAME,
    ): ProcessBuilder {
        require(piWebPassword.isNotBlank()) { "PI_WEB_PASSWORD must not be blank" }
        ensureHostDirectories()
        ensureGuestNetworkFiles(instanceName)

        val builder = pdnRuntime.exec(
            name = instanceName,
            command = listOf("/usr/local/bin/pi-mobile-boot.sh"),
            configuration = defaultConfiguration(),
        )

        val env = builder.environment()
        configureSeccompEnv(env, instanceName)
        env["UV_USE_IO_URING"] = "0"
        env["LANG"] = "C.UTF-8"
        env["LC_ALL"] = "C.UTF-8"
        env["PI_WEB_PASSWORD"] = piWebPassword
        env["PI_WEB_NO_OPEN"] = "1"
        env["PI_WEB_SKIP_VERSION_CHECK"] = "1"
        env["PI_WEB_HOSTNAME"] = "127.0.0.1"
        env["PORT"] = "30141"
        env["PI_WEB_IDLE_TIMEOUT_MS"] = "0"
        extraEnv.forEach { (key, value) ->
            if (key.isNotBlank() && !key.contains('=')) {
                env[key] = value
            }
        }
        return builder
    }

    /**
     * Builds a ProcessBuilder for an interactive Bash login shell in `/workspace`.
     */
    fun buildInteractiveShellProcess(
        extraEnv: Map<String, String> = emptyMap(),
        instanceName: String = ROOTFS_INSTANCE_NAME,
    ): ProcessBuilder {
        ensureHostDirectories()
        ensureGuestNetworkFiles(instanceName)

        val builder = pdnRuntime.login(
            name = instanceName,
            configuration = defaultConfiguration(),
        )
        val env = builder.environment()
        configureSeccompEnv(env, instanceName)
        env["UV_USE_IO_URING"] = "0"
        env["TERM"] = "xterm-256color"
        env["LANG"] = "C.UTF-8"
        env["LC_ALL"] = "C.UTF-8"
        extraEnv.forEach { (key, value) ->
            if (key.isNotBlank() && !key.contains('=')) {
                env[key] = value
            }
        }
        return builder
    }

    private fun runBoundedInPty(builder: ProcessBuilder, timeoutMs: Long): PtyExecResult {
        val session = try {
            PdnTerminalSession.start(builder, 24, 120)
        } catch (e: Exception) {
            return PtyExecResult(
                status = null,
                output = "",
                timedOut = false,
                error = e.message ?: e.javaClass.simpleName,
            )
        }

        val outBuf = ByteArrayOutputStream()
        val readBuf = ByteArray(4096)
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var exitStatus: PdnTerminalStatus? = null
        var timedOut = false

        try {
            while (true) {
                var gotData = false
                while (true) {
                    val n = try {
                        session.read(readBuf)
                    } catch (_: Throwable) {
                        -1
                    }
                    if (n > 0) {
                        outBuf.write(readBuf, 0, n)
                        gotData = true
                    } else {
                        break
                    }
                }

                exitStatus = runCatching { session.poll() }.getOrNull()
                if (exitStatus != null) {
                    // Drain any trailing bytes flushed right before process exit
                    val drainDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(150L)
                    while (System.nanoTime() < drainDeadline) {
                        val n = runCatching { session.read(readBuf) }.getOrDefault(-1)
                        if (n > 0) {
                            outBuf.write(readBuf, 0, n)
                        } else if (n < 0) {
                            break
                        } else {
                            Thread.sleep(10L)
                        }
                    }
                    break
                }

                if (System.nanoTime() >= deadlineNs) {
                    timedOut = true
                    break
                }

                if (!gotData) {
                    Thread.sleep(20L)
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            timedOut = true
        } finally {
            terminateProcessGroup(session, gracePeriodMs = 1_000L)
        }

        return PtyExecResult(
            status = exitStatus,
            output = outBuf.toString(StandardCharsets.UTF_8),
            timedOut = timedOut,
        )
    }

    /**
     * Upgrades `@agegr/pi-web` globally inside the container using the official npmjs registry.
     */
    fun upgradePiWebLatest(
        extraEnv: Map<String, String> = emptyMap(),
        instanceName: String = ROOTFS_INSTANCE_NAME,
        onOutputLine: (String) -> Unit = {},
    ): SmokeTestResult {
        ensureHostDirectories()
        ensureGuestNetworkFiles(instanceName)

        val builder = pdnRuntime.exec(
            name = instanceName,
            command = listOf(
                "/bin/bash",
                "-lc",
                "npm config set registry https://registry.npmjs.org/ && npm install -g @agegr/pi-web@latest && npm cache clean --force",
            ),
            configuration = defaultConfiguration(),
        )
        val env = builder.environment()
        configureSeccompEnv(env, instanceName)
        env["UV_USE_IO_URING"] = "0"
        env["LANG"] = "C.UTF-8"
        extraEnv.forEach { (k, v) ->
            if (k.isNotBlank() && !k.contains('=')) env[k] = v
        }

        val combined = StringBuilder()
        val result: PdnResult = try {
            operations.run(
                builder,
                object : PdnListener {
                    override fun onStdout(data: ByteArray) {
                        val text = String(data, StandardCharsets.UTF_8)
                        combined.append(text)
                        text.lines().filter { it.isNotBlank() }.forEach(onOutputLine)
                    }

                    override fun onStderr(data: ByteArray) {
                        val text = String(data, StandardCharsets.UTF_8)
                        combined.append(text)
                        text.lines().filter { it.isNotBlank() }.forEach(onOutputLine)
                    }
                },
            )
        } catch (e: Exception) {
            return SmokeTestResult(
                success = false,
                nodeVersion = "",
                piWebVersion = "",
                rawOutput = combined.toString(),
                errorMessage = e.message ?: e.javaClass.simpleName,
            )
        }

        if (!result.isSuccess) {
            return SmokeTestResult(
                success = false,
                nodeVersion = "",
                piWebVersion = "",
                rawOutput = combined.toString(),
                errorMessage = result.message ?: "npm upgrade exited with ${result.exitCode}",
            )
        }
        return SmokeTestResult(
            success = true,
            nodeVersion = readInstalledNodeVersion(instanceName),
            piWebVersion = readInstalledPiWebVersion(instanceName),
            rawOutput = combined.toString(),
        )
    }

    /**
     * Terminates an entire PRoot + Node process group safely:
     * sends SIGTERM to `-pgid`, waits up to [gracePeriodMs] (3000ms default),
     * then sends SIGKILL to `-pgid` and reaps the child before closing the PTY fd.
     */
    fun terminateProcessGroup(session: PdnTerminalSession, gracePeriodMs: Long = 3_000L) {
        val pid = session.pid
        try {
            if (session.poll() == null) {
                PtyNative.signal(pid, SIGTERM)
                val exited = runCatching { session.waitFor(gracePeriodMs) }.getOrNull()
                if (exited == null && runCatching { session.poll() }.getOrNull() == null) {
                    PtyNative.signal(pid, SIGKILL)
                    runCatching { session.waitFor(1_500L) }
                }
            }
        } catch (_: Throwable) {
            runCatching { PtyNative.signal(pid, SIGKILL) }
        } finally {
            runCatching { session.close() }
        }
    }

    /**
     * Probes once whether PRoot seccomp BPF acceleration works on this device kernel
     * (fast 5x-10x syscall path). Falls back to `PROOT_NO_SECCOMP=1` if the probe
     * fails or times out (e.g., kernels where seccomp clone loops occur).
     */
    private fun configureSeccompEnv(env: MutableMap<String, String>, instanceName: String) {
        if (seccompWorks(instanceName)) {
            env.remove("PROOT_NO_SECCOMP")
        } else {
            env["PROOT_NO_SECCOMP"] = "1"
        }
    }

    private fun seccompWorks(instanceName: String): Boolean {
        cachedSeccompWorking?.let { return it }
        synchronized(seccompProbeLock) {
            cachedSeccompWorking?.let { return it }
            val root = File(rootfsBaseDir, instanceName)
            if (!File(root, "bin/sh").exists() || !File(root, "bin/true").exists()) {
                return false
            }
            val works = runCatching {
                val builder = pdnRuntime.exec(
                    name = instanceName,
                    command = listOf("/bin/sh", "-c", "/bin/true; /bin/true"),
                    configuration = defaultConfiguration(),
                )
                builder.environment().remove("PROOT_NO_SECCOMP")
                runBoundedInPty(builder, 6_000L).isSuccess
            }.getOrDefault(false)
            cachedSeccompWorking = works
            return works
        }
    }

    private fun defaultConfiguration(): PdnConfiguration {
        val binds = listOf(
            PdnBind(workspaceDir, "/workspace"),
            PdnBind(piAgentDir, "/root/.pi/agent"),
        )
        return PdnConfiguration(
            "root",
            "/workspace",
            binds,
            emptyMap(),
        )
    }

    companion object {
        const val ROOTFS_INSTANCE_NAME = "debian-pi"
        private const val SIGTERM = 15
        private const val SIGKILL = 9
        private val NODE_MAJOR_REGEX = Regex("""#define\s+NODE_MAJOR_VERSION\s+(\d+)""")
        private val NODE_MINOR_REGEX = Regex("""#define\s+NODE_MINOR_VERSION\s+(\d+)""")
        private val NODE_PATCH_REGEX = Regex("""#define\s+NODE_PATCH_VERSION\s+(\d+)""")
        private val seccompProbeLock = Any()

        @Volatile
        private var cachedSeccompWorking: Boolean? = null
    }
}
