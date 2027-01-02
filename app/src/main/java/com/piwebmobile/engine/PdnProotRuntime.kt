// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Pure-PRoot wrapper around `io.github.emerladd:pdn-engine:1.3.0` (no `chdn` / no `chroot`).
 *
 * Key responsibilities:
 * - Binds `/workspace` -> `filesDir/workspace` and `/root/.pi/agent` -> `filesDir/pi-agent`.
 * - Persists seccomp BPF acceleration probe result (including `PDN_PROFILE=1` kernel filter type
 *   `stacked`/`full`/`native`) per kernel fingerprint on disk so subsequent restarts take 0ms.
 * - Patches guest rootfs on disk (inspired by RikkaHub's `RootfsPatcher`): sticky `1777` on `/tmp`
 *   & `/var/tmp`, `/etc/group` Android supplementary GIDs, `/etc/resolv.conf` & `/etc/hosts`,
 *   fast direct-next boot script, `@earendil-works/pi-coding-agent` official pre-bundled entry,
 *   and deferred `instrumentation-node` SDK preload.
 * - Terminates PRoot process trees reliably using both `-pgid` and RikkaHub's `/proc` `TracerPid`
 *   tracee scan so detached child processes never survive as port-holding orphans.
 * - Injects `PI_WEB_PASSWORD` exclusively via process env (never `--env` CLI args).
 */
package com.piwebmobile.engine

import android.content.Context
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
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
import java.nio.file.Files
import java.nio.file.LinkOption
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

class PdnProotRuntime(
    context: Context,
    val rootfsBaseDir: File,
    val workspaceDir: File,
    val piAgentDir: File,
    val cacheDir: File,
) {
    private val appContext = context.applicationContext
    private val seccompCacheFile = File(appContext.filesDir, ".pdn-seccomp-cache")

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

    /**
     * Patches guest networking, POSIX permissions, Android supplementary GIDs, fast boot script,
     * and Pi-Web PRoot performance optimizations directly on disk (zero PRoot spawn overhead).
     */
    fun ensureGuestNetworkFiles(instanceName: String = ROOTFS_INSTANCE_NAME) {
        val root = File(rootfsBaseDir, instanceName)
        if (!root.isDirectory) return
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

        // RikkaHub RootfsPatcher practices: sticky 1777 on /tmp & /var/tmp + /etc/group Android GIDs
        ensureTempDirPermissions(root)
        ensureAndroidGroupNames(etcDir)

        // Ensure persistent Node 22 V8 compile cache dir, fast boot script & pi-web PRoot optimizations
        val compileCacheDir = File(root, "var/cache/node-compile-cache")
        if (!compileCacheDir.isDirectory) {
            runCatching { compileCacheDir.mkdirs() }
        }
        ensureFastBootScript(root)
        ensurePiWebProotOptimizations(root)
    }

    /**
     * Cleans stale temporary files in PRoot temp dir and guest `/tmp` (without following symlinks).
     * Should be called only on cold app boot before starting the engine.
     */
    fun cleanupStaleTempFiles(instanceName: String = ROOTFS_INSTANCE_NAME) {
        val root = File(rootfsBaseDir, instanceName)
        if (!root.isDirectory) return
        deleteDirContentsNoFollow(File(root, "tmp"))
        val varDir = File(root, "var")
        if (varDir.isDirectory && !Files.isSymbolicLink(varDir.toPath())) {
            deleteDirContentsNoFollow(File(varDir, "tmp"))
        }
        // Remove any leftover staging bundle from an interrupted PRoot export
        val staleExportBundle = File(root, BUNDLED_HOST_DATA_DIR)
        if (Files.exists(staleExportBundle.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            deleteRecursivelyNoFollow(staleExportBundle)
        }
    }

    private fun deleteDirContentsNoFollow(dir: File) {
        val path = dir.toPath()
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return
        runCatching {
            dir.listFiles()?.forEach { child ->
                deleteRecursivelyNoFollow(child)
            }
        }
    }

    private fun deleteRecursivelyNoFollow(file: File) {
        val path = file.toPath()
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            file.listFiles()?.forEach { deleteRecursivelyNoFollow(it) }
        }
        runCatching { Files.deleteIfExists(path) }
    }

    private fun ensureTempDirPermissions(root: File) {
        listOf("tmp", "var/tmp", "root").forEach { rel ->
            val dir = File(root, rel)
            if (!Files.isSymbolicLink(dir.toPath()) && !dir.isDirectory) {
                runCatching { dir.mkdirs() }
            }
        }
        // Sticky bit 01777 (decimal 1023) is required by CLI tools creating Unix sockets in /tmp
        listOf(File(root, "tmp"), File(root, "var/tmp")).forEach { dir ->
            if (!Files.isSymbolicLink(dir.toPath()) && dir.isDirectory) {
                runCatching { Os.chmod(dir.absolutePath, 0x3FF) }
            }
        }
        val rootHome = File(root, "root")
        if (!Files.isSymbolicLink(rootHome.toPath()) && rootHome.isDirectory) {
            runCatching { Os.chmod(rootHome.absolutePath, 0x1C0) } // 0700
        }
    }

    private fun ensureAndroidGroupNames(etcDir: File) {
        val statusFile = File("/proc/self/status")
        if (!statusFile.isFile) return
        val groupIds = runCatching {
            statusFile.useLines { lines ->
                val line = lines.firstOrNull { it.startsWith("Groups:") } ?: return@useLines emptyList()
                line.removePrefix("Groups:")
                    .trim()
                    .split(WHITESPACE_REGEX)
                    .mapNotNull { it.toLongOrNull() }
                    .filter { it > 0L }
                    .distinct()
            }
        }.getOrDefault(emptyList())
        if (groupIds.isEmpty()) return

        runCatching {
            val groupFile = File(etcDir, "group")
            if (!groupFile.exists()) {
                groupFile.writeText("root:x:0:\n", StandardCharsets.UTF_8)
            }
            val existingLines = groupFile.readLines(StandardCharsets.UTF_8)
            val existingIds = existingLines.mapNotNull { it.split(':').getOrNull(2)?.toLongOrNull() }.toSet()
            val existingNames = existingLines.mapNotNull { it.substringBefore(':').takeIf { n -> n.isNotBlank() } }.toSet()
            val additions = groupIds
                .filter { it !in existingIds }
                .map { id ->
                    val baseName = "android_gid_$id"
                    val name = if (baseName in existingNames) "${baseName}_pi" else baseName
                    "$name:x:$id:"
                }
            if (additions.isEmpty()) return@runCatching
            val currentText = groupFile.readText(StandardCharsets.UTF_8)
            val prefix = if (currentText.isNotEmpty() && !currentText.endsWith("\n")) "\n" else ""
            groupFile.appendText(prefix + additions.joinToString("\n") + "\n", StandardCharsets.UTF_8)
        }
    }

    private fun ensureFastBootScript(root: File) {
        val bootScript = File(root, "usr/local/bin/pi-mobile-boot.sh")
        if (!bootScript.parentFile.isDirectory) return
        val current = runCatching { bootScript.readText(StandardCharsets.UTF_8) }.getOrNull()
        if (current != null && current.contains("NODE_COMPILE_CACHE") && current.contains("next-server.js")) {
            return
        }
        runCatching {
            bootScript.writeText(FAST_BOOT_SCRIPT, StandardCharsets.UTF_8)
            bootScript.setExecutable(true, false)
        }
    }

    /**
     * Applies two high-impact PRoot startup optimizations in-place (works on both existing
     * and freshly installed Rootfs, and re-applies cleanly after `npm install -g @agegr/pi-web@latest`):
     * 1. Points `@earendil-works/pi-coding-agent` entry to its official pre-bundled
     *    `./dist/bundle/index.js` (24 chunks vs 366+ files, cutting PRoot ptrace syscalls by ~10x).
     * 2. Defers Next.js `instrumentation-node` startup SDK preload by 2500ms so `/api/web-auth`
     *    and initial `/` HTML answer immediately.
     */
    private fun ensurePiWebProotOptimizations(root: File) {
        val piWebDir = File(root, "usr/local/lib/node_modules/@agegr/pi-web")
        if (!piWebDir.isDirectory) return

        // 1. Switch @earendil-works/pi-coding-agent to its official dist/bundle/index.js
        runCatching {
            val agentDir = File(piWebDir, "node_modules/@earendil-works/pi-coding-agent")
            val bundleEntry = File(agentDir, "dist/bundle/index.js")
            val pkgJsonFile = File(agentDir, "package.json")
            if (bundleEntry.isFile && pkgJsonFile.isFile) {
                val raw = pkgJsonFile.readText(StandardCharsets.UTF_8)
                val pkg = JSONObject(raw)
                var changed = false
                if (pkg.optString("main") != "./dist/bundle/index.js") {
                    pkg.put("main", "./dist/bundle/index.js")
                    changed = true
                }
                val exportsObj = pkg.optJSONObject("exports")
                val dotExport = exportsObj?.opt(".")
                if (dotExport is String && dotExport != "./dist/bundle/index.js") {
                    exportsObj.put(".", "./dist/bundle/index.js")
                    changed = true
                } else if (dotExport is JSONObject && dotExport.optString("import") != "./dist/bundle/index.js") {
                    dotExport.put("import", "./dist/bundle/index.js")
                    changed = true
                }
                if (changed) {
                    pkgJsonFile.writeText(pkg.toString(2) + "\n", StandardCharsets.UTF_8)
                }
            }
        }

        // 2. Defer startup preload in Next.js instrumentation chunk so /api/web-auth responds right away
        runCatching {
            val serverDir = File(piWebDir, ".next/server")
            val instFile = File(serverDir, "instrumentation.js")
            val chunksDir = File(serverDir, "chunks")
            if (!instFile.isFile || !chunksDir.isDirectory) return@runCatching

            val instSrc = instFile.readText(StandardCharsets.UTF_8)
            val modId = INST_AGENT_MOD_REGEX.find(instSrc)?.groupValues?.getOrNull(1) ?: return@runCatching
            val preloadRegex = Regex(
                """Promise\.resolve\(\)\.then\((\w+)\.bind\(\1,$modId\)\)\.catch\(\(\)=>\{\}\)""",
            )
            chunksDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".js") }
                ?.forEach { chunk ->
                    val src = chunk.readText(StandardCharsets.UTF_8)
                    if (!src.contains("registerNodeInstrumentation")) return@forEach
                    if (src.contains("/*pi-mobile-deferred*/")) return@forEach
                    val match = preloadRegex.find(src) ?: return@forEach
                    val loaderVar = match.groupValues[1]
                    val replacement =
                        "setTimeout(()=>{/*pi-mobile-deferred*/Promise.resolve().then($loaderVar.bind($loaderVar,$modId)).catch(()=>{})},2500).unref()"
                    val replaced = src.replaceRange(match.range, replacement)
                    if (replaced != src) {
                        chunk.writeText(replaced, StandardCharsets.UTF_8)
                    }
                }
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
        env["NODE_COMPILE_CACHE"] = "/var/cache/node-compile-cache"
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
        env["NODE_COMPILE_CACHE"] = "/var/cache/node-compile-cache"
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

    /**
     * Forces seccomp disabled (`PROOT_NO_SECCOMP=1`) and persists the fallback if runtime
     * boot detects a kernel-specific seccomp stall/crash during server startup.
     */
    fun markSeccompFallbackRequired() {
        synchronized(seccompProbeLock) {
            cachedSeccompWorking = false
            lastSeccompSource = "runtime-fallback"
            lastKernelFilterMode = "off"
            persistSeccompDecision(false, "off")
        }
    }

    fun isSeccompEnabled(): Boolean = cachedSeccompWorking == true

    fun seccompDebugStatus(): String {
        val state = when (cachedSeccompWorking) {
            true -> "ON"
            false -> "OFF(PROOT_NO_SECCOMP=1)"
            null -> "UNSET"
        }
        val filterPart = lastKernelFilterMode?.let { ",filter=$it" }.orEmpty()
        return "seccomp=$state($lastSeccompSource$filterPart)"
    }

    fun bootModeDebugLabel(instanceName: String = ROOTFS_INSTANCE_NAME): String {
        val pkgDir = File(rootfsBaseDir, "$instanceName/usr/local/lib/node_modules/@agegr/pi-web")
        val directNext = File(pkgDir, "bin/next-server.js").isFile && File(pkgDir, ".next").isDirectory
        val agentPkg = File(pkgDir, "node_modules/@earendil-works/pi-coding-agent/package.json")
        val bundledAgent = runCatching {
            agentPkg.isFile && agentPkg.readText(StandardCharsets.UTF_8).contains("dist/bundle/index.js")
        }.getOrDefault(false)
        val base = if (directNext) "direct-next" else "pi-web-wrapper"
        return if (bundledAgent) "$base+bundle" else base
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
                    val drainDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(120L)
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
            terminateProcessGroup(session, gracePeriodMs = 800L)
        }

        return PtyExecResult(
            status = exitStatus,
            output = String(outBuf.toByteArray(), StandardCharsets.UTF_8),
            timedOut = timedOut,
        )
    }

    /**
     * Upgrades `@agegr/pi-web` globally inside the container using the official npmjs registry,
     * then immediately re-applies PRoot bundle/defer optimizations.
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
        env["NODE_COMPILE_CACHE"] = "/var/cache/node-compile-cache"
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

        // Re-apply bundle & deferred instrumentation patches on the newly upgraded @agegr/pi-web
        ensureGuestNetworkFiles(instanceName)

        return SmokeTestResult(
            success = true,
            nodeVersion = readInstalledNodeVersion(instanceName),
            piWebVersion = readInstalledPiWebVersion(instanceName),
            rawOutput = combined.toString(),
        )
    }

    /**
     * Terminates an entire PRoot + Node process tree safely (combining `-pgid` and RikkaHub's
     * `/proc` `TracerPid` tracee scan so no detached guest child survives as an orphan):
     * 1. Sends `SIGTERM` to the process group via `PtyNative.signal(pid, SIGTERM)` (which invokes `kill(-pid, SIGTERM)`).
     * 2. Waits up to [gracePeriodMs] for clean exit.
     * 3. If still alive, sends `SIGKILL` to every tracee whose `TracerPid == pid` via `Os.kill`
     *    BEFORE killing PRoot itself (preventing untraced orphan survivors), then `SIGKILL` to `-pgid`.
     */
    fun terminateProcessGroup(session: PdnTerminalSession, gracePeriodMs: Long = 1_000L) {
        val pid = session.pid
        try {
            if (pid > 1 && runCatching { session.poll() }.getOrNull() == null) {
                runCatching { PtyNative.signal(pid, SIGTERM) }
                val exited = runCatching { session.waitFor(gracePeriodMs) }.getOrNull()
                if (exited == null && runCatching { session.poll() }.getOrNull() == null) {
                    terminateTracedChildren(pid, OsConstants.SIGKILL)
                    runCatching { PtyNative.signal(pid, SIGKILL) }
                    runCatching { session.waitFor(1_000L) }
                }
            }
        } catch (_: Throwable) {
            if (pid > 1) {
                terminateTracedChildren(pid, OsConstants.SIGKILL)
                runCatching { PtyNative.signal(pid, SIGKILL) }
            }
        } finally {
            runCatching { session.close() }
        }
    }

    /**
     * Probes ONCE per device/kernel fingerprint whether PRoot seccomp BPF acceleration works,
     * enabling `PDN_PROFILE=1` strictly on this short probe to record the kernel's actual filter
     * mode (`stacked` / `full` / `native`), then persists the decision on disk for 0ms reuse.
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

            // Fast path: reuse persisted kernel-scoped decision (0ms on subsequent app launches)
            readPersistedSeccompDecision()?.let { (persisted, filterMode) ->
                cachedSeccompWorking = persisted
                lastSeccompSource = "disk-cache"
                lastKernelFilterMode = filterMode
                return persisted
            }

            val root = File(rootfsBaseDir, instanceName)
            if (!File(root, "bin/sh").exists() || !File(root, "bin/true").exists()) {
                lastSeccompSource = "missing-bin"
                return false
            }
            val probeStartNs = System.nanoTime()
            val probeAttempt = runCatching {
                val builder = pdnRuntime.exec(
                    name = instanceName,
                    command = listOf("/bin/sh", "-c", "/bin/true; /bin/true"),
                    configuration = defaultConfiguration(),
                )
                builder.environment().remove("PROOT_NO_SECCOMP")
                // Zero-cost diagnostic on the short probe only: logs `pdn-profile filter=stacked|full|native`
                builder.environment()["PDN_PROFILE"] = "1"
                runBoundedInPty(builder, 8_000L)
            }
            val probeRes = probeAttempt.getOrNull()
            val works = probeRes?.isSuccess == true
            val probeMs = (System.nanoTime() - probeStartNs) / 1_000_000L
            val detectedFilter = probeRes?.output?.let { out ->
                PDN_FILTER_REGEX.find(out)?.groupValues?.getOrNull(1)
            }
            val detail = when {
                probeAttempt.isFailure -> {
                    val t = probeAttempt.exceptionOrNull()
                    "exc:${t?.javaClass?.simpleName ?: "unknown"}"
                }
                probeRes == null -> "err"
                probeRes.isSuccess -> "ok"
                probeRes.timedOut -> "timeout"
                probeRes.error != null -> "err:${probeRes.error.take(24)}"
                else -> "exit=${probeRes.status?.exitCode}/sig=${probeRes.status?.signal}"
            }
            cachedSeccompWorking = works
            lastSeccompSource = "probed:${probeMs}ms:$detail"
            lastKernelFilterMode = detectedFilter
            persistSeccompDecision(works, detectedFilter)
            return works
        }
    }

    private fun currentKernelFingerprint(): String {
        val kernelRelease = runCatching { Os.uname().release }.getOrDefault("unknown")
        // v4 adds persisted PDN kernel filter mode (`stacked`/`full`/`native`) from PDN_PROFILE=1 probe
        return "v4|${Build.FINGERPRINT}|$kernelRelease"
    }

    private fun readPersistedSeccompDecision(): Pair<Boolean, String?>? {
        if (!seccompCacheFile.isFile) return null
        return runCatching {
            val lines = seccompCacheFile.readLines(StandardCharsets.UTF_8)
            if (lines.size >= 2 && lines[0] == currentKernelFingerprint()) {
                val works = when (lines[1].trim()) {
                    "1" -> true
                    "0" -> false
                    else -> null
                } ?: return@runCatching null
                val filterMode = lines.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
                works to filterMode
            } else {
                null
            }
        }.getOrNull()
    }

    private fun persistSeccompDecision(works: Boolean, filterMode: String?) {
        runCatching {
            seccompCacheFile.parentFile?.mkdirs()
            val filterLine = filterMode.orEmpty()
            seccompCacheFile.writeText(
                "${currentKernelFingerprint()}\n${if (works) "1" else "0"}\n$filterLine\n",
                StandardCharsets.UTF_8,
            )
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
        const val BUNDLED_HOST_DATA_DIR = ".pi-mobile-export"
        const val BUNDLED_MANIFEST_NAME = "bundle.json"
        const val BUNDLED_WORKSPACE_TAR = "workspace.tar"
        const val BUNDLED_PI_AGENT_TAR = "pi-agent.tar"
        private const val SIGTERM = 15
        private const val SIGKILL = 9
        private val NODE_MAJOR_REGEX = Regex("""#define\s+NODE_MAJOR_VERSION\s+(\d+)""")
        private val NODE_MINOR_REGEX = Regex("""#define\s+NODE_MINOR_VERSION\s+(\d+)""")
        private val NODE_PATCH_REGEX = Regex("""#define\s+NODE_PATCH_VERSION\s+(\d+)""")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val PDN_FILTER_REGEX = Regex("""pdn-profile\s+filter=([a-z]+)""")
        private val INST_AGENT_MOD_REGEX = Regex(
            """(\d+):\w+=>\{\w+\.exports=import\("@earendil-works/pi-coding-agent"\)\}""",
        )
        private val seccompProbeLock = Any()

        @Volatile
        private var cachedSeccompWorking: Boolean? = null

        @Volatile
        private var lastSeccompSource: String = "unset"

        @Volatile
        private var lastKernelFilterMode: String? = null

        /**
         * Scans `/proc/<pid>/status` for processes traced by [tracerPid] (RikkaHub `ProotTermination`
         * strategy) and sends [signal] directly via `Os.kill`. Runs multiple short passes when killing
         * so newly forked tracees cannot escape.
         */
        fun terminateTracedChildren(tracerPid: Int, signal: Int) {
            if (tracerPid <= 1) return
            val rounds = if (signal == OsConstants.SIGKILL) 3 else 1
            repeat(rounds) { round ->
                val tracees = traceesOf(tracerPid)
                if (tracees.isEmpty()) return
                tracees.forEach { childPid ->
                    try {
                        Os.kill(childPid, signal)
                    } catch (_: ErrnoException) {
                        // Already exited
                    }
                }
                if (round < rounds - 1) {
                    runCatching { Thread.sleep(40L) }
                }
            }
        }

        private fun traceesOf(tracerPid: Int): List<Int> {
            val entries = File("/proc").listFiles() ?: return emptyList()
            val result = mutableListOf<Int>()
            for (dir in entries) {
                val pid = dir.name.toIntOrNull() ?: continue
                if (pid == tracerPid) continue
                val tracer = runCatching {
                    File(dir, "status").useLines { lines ->
                        lines.firstOrNull { it.startsWith("TracerPid:") }
                            ?.substringAfter(':')
                            ?.trim()
                            ?.toIntOrNull()
                    }
                }.getOrNull()
                if (tracer == tracerPid) {
                    result.add(pid)
                }
            }
            return result
        }

        private const val FAST_BOOT_SCRIPT = """#!/usr/bin/env bash
set -euo pipefail

export HOME="/root"
export PATH="/usr/local/bin:/usr/bin:/bin"
export PI_WEB_NO_OPEN=1
export PI_WEB_SKIP_VERSION_CHECK=1
export PI_WEB_HOSTNAME="127.0.0.1"
export PORT="30141"
export PI_WEB_IDLE_TIMEOUT_MS=0
export NODE_COMPILE_CACHE="/var/cache/node-compile-cache"
mkdir -p "${'$'}NODE_COMPILE_CACHE" 2>/dev/null || true

PKG_DIR="/usr/local/lib/node_modules/@agegr/pi-web"
if [ -f "${'$'}PKG_DIR/bin/next-server.js" ] && [ -d "${'$'}PKG_DIR/.next" ]; then
  cd "${'$'}PKG_DIR"
  exec /usr/local/bin/node "${'$'}PKG_DIR/bin/next-server.js" start -H 127.0.0.1 -p 30141
fi

exec pi-web --no-open -H 127.0.0.1 -p 30141
"""
    }
}
