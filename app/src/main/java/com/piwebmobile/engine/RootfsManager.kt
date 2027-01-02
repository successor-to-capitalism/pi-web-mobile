// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Rootfs installation, verification, and atomic upgrade manager.
 *
 * Key responsibilities:
 * - Fetches `manifest.json`, resumes downloads via HTTP `Range`, and delegates SHA-256 verification
 *   directly to native C `pdn` (single pass, no redundant Java hash).
 * - Supports `.tar.zst` (fast Zstd), `.tar.xz`, `.tar.gz`, and `.tar` archives:
 *   - Online manifest installs use `pdn install custom` (native SHA-256 verification).
 *   - Local SAF imports (including exported PRoot backups from `pdn backup`) use `pdn restore`,
 *     which supports all 4 formats, automatically rebases PRoot `.l2s.*` hardlink symlinks across
 *     installs/devices, raises the extraction cap to 64 GiB, and avoids duplicate staging copies.
 * - Falls back to `org.tukaani.xz.XZInputStream` -> plain tar if native libarchive hits `archive_corrupt` on XZ.
 * - Upgrades atomically via `debian-pi-next` staging + disk binary check + `debian-pi-rollback`.
 */
package com.piwebmobile.engine

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.piwebmobile.data.InstalledRootfsMeta
import com.piwebmobile.data.PreferencesStore
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.fmt
import id.or.oo.pr.engine.PdnEvent
import id.or.oo.pr.engine.PdnListener
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream

data class BundledHostDataRestore(
    val workspaceRestored: Boolean = false,
    val workspaceFiles: Int = 0,
    val piAgentRestored: Boolean = false,
    val piAgentFiles: Int = 0,
) {
    val hasAny: Boolean
        get() = workspaceRestored || piAgentRestored
}

@Serializable
data class RootfsManifest(
    val rootfsVersion: String,
    val piWebVersion: String = "",
    val nodeVersion: String = "",
    val arch: String = "arm64-v8a",
    val url: String,
    val sha256: String,
    val sizeBytes: Long = 0L,
    val builtAt: String = "",
)

sealed interface RootfsInstallState {
    data object Idle : RootfsInstallState
    data class FetchingManifest(val url: String) : RootfsInstallState
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val resumed: Boolean,
    ) : RootfsInstallState

    data class Verifying(val message: String = "Verifying SHA-256...") : RootfsInstallState
    data class Extracting(val stage: String, val detail: String = "") : RootfsInstallState
    data class Ready(val meta: InstalledRootfsMeta) : RootfsInstallState
    data class Failed(val message: String) : RootfsInstallState
}

private enum class DetectedArchiveKind {
    ZSTD,
    XZ,
    GZIP,
    TAR,
    UNKNOWN,
}

class RootfsManager(
    context: Context,
    private val runtime: PdnProotRuntime,
    private val preferencesStore: PreferencesStore,
    private val logStore: EngineLogStore,
) {
    private val appContext = context.applicationContext
    private val downloadCacheDir = File(appContext.cacheDir, "rootfs-download")
    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow<RootfsInstallState>(RootfsInstallState.Idle)
    val state: StateFlow<RootfsInstallState> = _state.asStateFlow()

    @Volatile
    private var lastBundledRestore: BundledHostDataRestore? = null

    fun consumeLastBundledRestore(): BundledHostDataRestore? {
        val current = lastBundledRestore
        lastBundledRestore = null
        return current
    }

    fun isInstalled(): Boolean = runtime.isRootfsInstalled()

    fun availableStorageBytes(): Long {
        val stat = StatFs(appContext.filesDir.absolutePath)
        return stat.availableBytes
    }

    suspend fun fetchManifest(manifestUrl: String): RootfsManifest = withContext(Dispatchers.IO) {
        val trimmed = manifestUrl.trim()
        require(trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            "Invalid manifest URL: $trimmed"
        }
        _state.value = RootfsInstallState.FetchingManifest(trimmed)
        logStore.appendHostLog("Fetching Rootfs manifest from $trimmed")

        val request = Request.Builder()
            .url(trimmed)
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Manifest HTTP ${response.code}: ${response.message}")
            }
            val body = response.body.string()
            if (body.isBlank()) throw IOException("Empty manifest response")
            val manifest = json.decodeFromString<RootfsManifest>(body)
            require(manifest.arch == "arm64-v8a") { "Unsupported rootfs arch: ${manifest.arch}" }
            require(SHA256_REGEX.matches(manifest.sha256)) { "Invalid manifest SHA-256" }
            manifest
        }
    }

    /**
     * Full online installation or atomic update from manifest.json.
     * Delegates SHA-256 verification directly to native C `pdn` (single pass).
     */
    suspend fun installOrUpdateFromManifest(
        manifestUrl: String,
        onBeforeSwapStopEngine: suspend () -> Unit = {},
    ): InstalledRootfsMeta = withContext(Dispatchers.IO) {
        try {
            val manifest = fetchManifest(manifestUrl)
            preferencesStore.setManifestUrl(manifestUrl)

            val archiveFile = downloadWithResume(manifest)
            val kind = validateSupportedArchive(archiveFile)
            val meta = try {
                installVerifiedArchive(
                    archiveFile = archiveFile,
                    archiveKind = kind,
                    expectedSha256 = manifest.sha256.lowercase(),
                    rootfsVersion = manifest.rootfsVersion,
                    manifestNodeVersion = manifest.nodeVersion,
                    manifestPiWebVersion = manifest.piWebVersion,
                    onBeforeSwapStopEngine = onBeforeSwapStopEngine,
                )
            } catch (e: Exception) {
                if (e.message?.contains("archive_checksum_mismatch", ignoreCase = true) == true) {
                    runCatching { archiveFile.delete() }
                }
                throw e
            }

            runCatching { archiveFile.delete() }
            _state.value = RootfsInstallState.Ready(meta)
            meta
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            logStore.appendHostLog("Rootfs install failed: $msg")
            _state.value = RootfsInstallState.Failed(msg)
            throw e
        }
    }

    /**
     * Offline installation or atomic update from a user-selected SAF URI
     * (.tar.zst / .tar.xz / .tar.gz / .tar) using the proven `PdnOperations.run(installCustomArchive)`
     * protocol (eliminating raw stdin pipe hangs while avoiding redundant double SHA-256 hashing).
     */
    suspend fun installOrUpdateFromSafUri(
        uri: Uri,
        expectedSha256: String? = null,
        onBeforeSwapStopEngine: suspend () -> Unit = {},
    ): InstalledRootfsMeta = withContext(Dispatchers.IO) {
        if (!downloadCacheDir.isDirectory) downloadCacheDir.mkdirs()
        val stagedArchive = File(downloadCacheDir, "local-import.bin")
        try {
            val totalSize = queryUriSizeBytes(uri)
            _state.value = RootfsInstallState.Downloading(0L, totalSize, resumed = false)
            logStore.appendHostLog("Staging local rootfs archive from SAF URI (size=$totalSize bytes)...")

            var copied = 0L
            var lastEmit = 0L
            val needJavaHash = !expectedSha256.isNullOrBlank()
            val digest = if (needJavaHash) MessageDigest.getInstance("SHA-256") else null

            appContext.contentResolver.openInputStream(uri)?.use { input ->
                BufferedOutputStream(FileOutputStream(stagedArchive), 128 * 1024).use { output ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest?.update(buf, 0, read)
                        copied += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L || (totalSize > 0L && copied >= totalSize)) {
                            _state.value = RootfsInstallState.Downloading(copied, totalSize, resumed = false)
                            lastEmit = now
                        }
                    }
                    output.flush()
                }
            } ?: throw IOException("Unable to open selected archive URI")
            _state.value = RootfsInstallState.Downloading(copied, totalSize, resumed = false)

            val validatedSha = if (digest != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!expectedSha256.equals(actual, ignoreCase = true)) {
                    throw IOException("SHA-256 mismatch: expected $expectedSha256, got $actual")
                }
                actual
            } else {
                null
            }

            val kind = validateSupportedArchive(stagedArchive)
            val versionLabel = validatedSha?.let { "local-${it.take(8)}" }
                ?: "local-${kind.name.lowercase()}"

            val meta = installVerifiedArchive(
                archiveFile = stagedArchive,
                archiveKind = kind,
                expectedSha256 = validatedSha,
                rootfsVersion = versionLabel,
                useRestoreProtocol = true,
                onBeforeSwapStopEngine = onBeforeSwapStopEngine,
            )
            _state.value = RootfsInstallState.Ready(meta)
            meta
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            logStore.appendHostLog("Local rootfs import failed: $msg")
            _state.value = RootfsInstallState.Failed(msg)
            throw e
        } finally {
            runCatching { stagedArchive.delete() }
        }
    }

    private fun validateSupportedArchive(sourceFile: File): DetectedArchiveKind {
        val kind = detectArchiveKind(sourceFile)
        logStore.appendHostLog("Detected archive format: $kind (size=${sourceFile.length()} bytes)")
        if (kind == DetectedArchiveKind.UNKNOWN) {
            val preview = readHeaderDiagnostic(sourceFile)
            throw IOException(
                fmt(
                    AppI18n.strings().rootfsUnsupportedFormatFmt,
                    "size" to sourceFile.length(),
                    "preview" to preview,
                ),
            )
        }
        return kind
    }

    private fun detectArchiveKind(file: File): DetectedArchiveKind {
        if (!file.isFile || file.length() < 6L) return DetectedArchiveKind.UNKNOWN
        val head = ByteArray(512)
        val n = FileInputStream(file).use { readUpTo(it, head) }
        if (n < 6) return DetectedArchiveKind.UNKNOWN

        // ZSTD: 28 B5 2F FD
        if (head[0] == 0x28.toByte() && head[1] == 0xB5.toByte() &&
            head[2] == 0x2F.toByte() && head[3] == 0xFD.toByte()
        ) {
            return DetectedArchiveKind.ZSTD
        }
        // XZ: FD 37 7A 58 5A 00
        if (head[0] == 0xFD.toByte() && head[1] == 0x37.toByte() &&
            head[2] == 0x7A.toByte() && head[3] == 0x58.toByte() &&
            head[4] == 0x5A.toByte() && head[5] == 0x00.toByte()
        ) {
            return DetectedArchiveKind.XZ
        }
        // GZIP: 1F 8B
        if (head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte()) {
            return DetectedArchiveKind.GZIP
        }
        // TAR: "ustar" at byte offset 257
        if (n >= 263 &&
            head[257] == 'u'.code.toByte() && head[258] == 's'.code.toByte() &&
            head[259] == 't'.code.toByte() && head[260] == 'a'.code.toByte() &&
            head[261] == 'r'.code.toByte()
        ) {
            return DetectedArchiveKind.TAR
        }
        return DetectedArchiveKind.UNKNOWN
    }

    private fun readHeaderDiagnostic(file: File): String {
        val s = AppI18n.strings()
        val buf = ByteArray(24)
        val n = runCatching { FileInputStream(file).use { readUpTo(it, buf) } }.getOrDefault(0)
        if (n <= 0) return s.rootfsEmptyFile
        val hex = buf.take(n.coerceAtMost(12)).joinToString(" ") { "%02X".format(it) }
        val ascii = buf.take(n.coerceAtMost(24)).map { b ->
            val c = b.toInt() and 0xFF
            if (c in 32..126) c.toChar() else '.'
        }.joinToString("")
        return fmt(s.rootfsHeaderDiagFmt, "hex" to hex, "ascii" to ascii)
    }

    private fun readUpTo(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val r = input.read(buf, total, buf.size - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun queryUriSizeBytes(uri: Uri): Long {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) c.getLong(idx) else -1L
                } else {
                    -1L
                }
            } ?: -1L
        }.getOrDefault(-1L)
    }

    private suspend fun downloadWithResume(manifest: RootfsManifest): File {
        if (!downloadCacheDir.isDirectory && !downloadCacheDir.mkdirs()) {
            throw IOException("Cannot create download cache directory")
        }
        val target = File(downloadCacheDir, "rootfs-${manifest.sha256.lowercase().take(16)}.archive")
        downloadCacheDir.listFiles()?.forEach { file ->
            if (file != target && file.name.startsWith("rootfs-")) {
                file.delete()
            }
        }

        if (target.isFile && manifest.sizeBytes > 0 && target.length() == manifest.sizeBytes) {
            logStore.appendHostLog("Reusing completed download cache (${target.length()} bytes)")
            _state.value = RootfsInstallState.Downloading(target.length(), manifest.sizeBytes, resumed = true)
            return target
        }

        var existingBytes = if (target.isFile) target.length() else 0L
        if (manifest.sizeBytes > 0 && existingBytes > manifest.sizeBytes) {
            target.delete()
            existingBytes = 0L
        }

        val requestBuilder = Request.Builder().url(manifest.url).get()
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        logStore.appendHostLog(
            if (existingBytes > 0L) "Resuming download from $existingBytes bytes"
            else "Starting rootfs download (${manifest.sizeBytes} bytes)",
        )

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 416) {
                target.delete()
                return downloadFullFresh(manifest, target)
            }
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("Download HTTP ${response.code}: ${response.message}")
            }

            val append = response.code == 206 && existingBytes > 0L
            if (!append) {
                existingBytes = 0L
            }
            val body = response.body
            val contentLen = body.contentLength()
            val totalBytes = when {
                manifest.sizeBytes > 0 -> manifest.sizeBytes
                contentLen > 0 -> existingBytes + contentLen
                else -> -1L
            }

            streamToFile(body.byteStream(), target, append, existingBytes, totalBytes)
        }
        return target
    }

    private suspend fun downloadFullFresh(manifest: RootfsManifest, target: File): File {
        val request = Request.Builder().url(manifest.url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download HTTP ${response.code}: ${response.message}")
            }
            val body = response.body
            val total = if (manifest.sizeBytes > 0) manifest.sizeBytes else body.contentLength()
            streamToFile(body.byteStream(), target, append = false, startOffset = 0L, totalBytes = total)
        }
        return target
    }

    private suspend fun streamToFile(
        input: InputStream,
        target: File,
        append: Boolean,
        startOffset: Long,
        totalBytes: Long,
    ) {
        var downloaded = startOffset
        var lastEmit = 0L
        FileOutputStream(target, append).use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
                downloaded += read
                val now = System.currentTimeMillis()
                if (now - lastEmit >= 150L || (totalBytes > 0 && downloaded >= totalBytes)) {
                    _state.value = RootfsInstallState.Downloading(downloaded, totalBytes, resumed = append)
                    lastEmit = now
                }
            }
            out.fd.sync()
        }
        _state.value = RootfsInstallState.Downloading(downloaded, totalBytes, resumed = append)
    }

    private suspend fun installVerifiedArchive(
        archiveFile: File,
        archiveKind: DetectedArchiveKind,
        expectedSha256: String?,
        rootfsVersion: String,
        manifestNodeVersion: String = "",
        manifestPiWebVersion: String = "",
        useRestoreProtocol: Boolean = false,
        onBeforeSwapStopEngine: suspend () -> Unit,
    ): InstalledRootfsMeta {
        runtime.ensureHostDirectories()

        val targetAlias = PdnProotRuntime.ROOTFS_INSTANCE_NAME
        val targetDir = runtime.defaultRootfsDir
        val rollbackDir = File(runtime.rootfsBaseDir, ROLLBACK_INSTANCE_NAME)
        var movedExistingToRollback = false

        // Clean any leftover staging/rollback directories from previously interrupted runs
        cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
        cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)

        if (targetDir.exists()) {
            _state.value = RootfsInstallState.Extracting(
                "stopping",
                AppI18n.strings().settingsBusyExportRootfsStopping,
            )
            logStore.appendHostLog("Stopping engine & terminals before replacing existing Rootfs...")
            onBeforeSwapStopEngine()

            if (!targetDir.renameTo(rollbackDir)) {
                throw IOException("Failed to move existing rootfs to rollback directory before import")
            }
            movedExistingToRollback = true
            logStore.appendHostLog("Moved existing Rootfs to '$ROLLBACK_INSTANCE_NAME' (atomic rollback ready).")
        }

        val modeLabel = if (useRestoreProtocol) "pdn restore" else "pdn install"
        _state.value = RootfsInstallState.Extracting("extracting", "Extracting ARM64 Debian rootfs...")
        logStore.appendHostLog("Extracting $archiveKind rootfs directly into '$targetAlias' via $modeLabel...")

        try {
            var installResult = if (useRestoreProtocol) {
                runPdnRestoreArchive(targetAlias, archiveFile)
            } else {
                runPdnInstallArchive(targetAlias, archiveFile, expectedSha256)
            }

            if (!installResult.isSuccess &&
                installResult.code == "archive_corrupt" &&
                archiveKind == DetectedArchiveKind.XZ
            ) {
                logStore.appendHostLog(
                    "Native XZ extraction reported archive_corrupt (${installResult.message}); " +
                        "falling back to XZInputStream -> plain tar...",
                )
                cleanupInstanceIfExists(targetAlias)
                _state.value = RootfsInstallState.Extracting("decompressing-xz", AppI18n.strings().rootfsDecompressingXz)
                val fallbackTar = File(downloadCacheDir, "fallback-rootfs.tar")
                try {
                    decompressXzToPlainTar(archiveFile, fallbackTar)
                    _state.value = RootfsInstallState.Extracting("extracting", "Extracting plain tar rootfs...")
                    installResult = if (useRestoreProtocol) {
                        runPdnRestoreArchive(targetAlias, fallbackTar)
                    } else {
                        runPdnInstallArchive(targetAlias, fallbackTar, null)
                    }
                } finally {
                    runCatching { fallbackTar.delete() }
                }
            }

            if (!installResult.isSuccess) {
                throw IOException(
                    "Rootfs extraction failed (${installResult.code}): ${installResult.message}",
                )
            }

            val meta = finalizeInstalledRootfs(
                expectedSha256 = expectedSha256.orEmpty(),
                rootfsVersion = rootfsVersion,
                manifestNodeVersion = manifestNodeVersion,
                manifestPiWebVersion = manifestPiWebVersion,
            )

            if (movedExistingToRollback) {
                cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)
            }
            return meta
        } catch (e: Exception) {
            if (movedExistingToRollback) {
                logStore.appendHostLog("Import failed (${e.message}); rolling back previous Rootfs...")
                cleanupInstanceIfExists(targetAlias)
                if (rollbackDir.exists() && !targetDir.exists()) {
                    val restored = rollbackDir.renameTo(targetDir)
                    logStore.appendHostLog("Rollback of previous Rootfs: ${if (restored) "succeeded" else "failed"}.")
                }
            } else {
                cleanupInstanceIfExists(targetAlias)
            }
            throw e
        }
    }

    private suspend fun decompressXzToPlainTar(xzFile: File, tarOut: File) {
        if (tarOut.exists()) tarOut.delete()
        XZInputStream(BufferedInputStream(FileInputStream(xzFile), 64 * 1024)).use { xzis ->
            BufferedOutputStream(FileOutputStream(tarOut), 64 * 1024).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val r = xzis.read(buf)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                }
            }
        }
    }

    private suspend fun finalizeInstalledRootfs(
        expectedSha256: String,
        rootfsVersion: String,
        manifestNodeVersion: String = "",
        manifestPiWebVersion: String = "",
    ): InstalledRootfsMeta {
        val alias = PdnProotRuntime.ROOTFS_INSTANCE_NAME
        if (!runtime.isRootfsInstalled(alias)) {
            throw IOException(AppI18n.strings().rootfsMissingBinaries)
        }

        runtime.ensureGuestNetworkFiles(alias)
        val detectedNodeVersion = runtime.readInstalledNodeVersion(alias)
            .ifBlank { manifestNodeVersion }
        val detectedPiWebVersion = runtime.readInstalledPiWebVersion(alias)
            .ifBlank { manifestPiWebVersion }
        logStore.appendHostLog(
            "Rootfs files verified on disk (Node=${detectedNodeVersion.ifBlank { "unknown" }}, " +
                "pi-web=${detectedPiWebVersion.ifBlank { "unknown" }}).",
        )

        // Auto-detect and restore optional bundled host data (/workspace and/or ~/.pi/agent)
        // embedded by the app's "Export Full PRoot Environment" feature.
        lastBundledRestore = restoreBundledHostDataIfPresent(runtime.defaultRootfsDir)

        val meta = InstalledRootfsMeta(
            rootfsVersion = rootfsVersion,
            piWebVersion = detectedPiWebVersion,
            nodeVersion = detectedNodeVersion,
            sha256 = expectedSha256,
            installedAtEpochMs = System.currentTimeMillis(),
        )
        preferencesStore.saveInstalledRootfsMeta(meta)
        return meta
    }

    private suspend fun restoreBundledHostDataIfPresent(rootfsDir: File): BundledHostDataRestore? {
        val bundleDir = File(rootfsDir, PdnProotRuntime.BUNDLED_HOST_DATA_DIR)
        if (!bundleDir.exists() || Files.isSymbolicLink(bundleDir.toPath()) || !bundleDir.isDirectory) {
            return null
        }

        val workspaceTar = File(bundleDir, PdnProotRuntime.BUNDLED_WORKSPACE_TAR)
        val piAgentTar = File(bundleDir, PdnProotRuntime.BUNDLED_PI_AGENT_TAR)
        var workspaceRestored = false
        var workspaceFiles = 0
        var piAgentRestored = false
        var piAgentFiles = 0

        try {
            if (workspaceTar.isFile && !Files.isSymbolicLink(workspaceTar.toPath())) {
                _state.value = RootfsInstallState.Extracting(
                    "restoring-data",
                    AppI18n.strings().rootfsRestoringBundledWorkspace,
                )
                if (!runtime.workspaceDir.isDirectory) runtime.workspaceDir.mkdirs()
                workspaceFiles = extractPlainTarSafely(workspaceTar, runtime.workspaceDir)
                workspaceRestored = true
                logStore.appendHostLog("Auto-restored bundled /workspace from archive ($workspaceFiles files).")
            }

            if (piAgentTar.isFile && !Files.isSymbolicLink(piAgentTar.toPath())) {
                _state.value = RootfsInstallState.Extracting(
                    "restoring-data",
                    AppI18n.strings().rootfsRestoringBundledPiAgent,
                )
                if (!runtime.piAgentDir.isDirectory) runtime.piAgentDir.mkdirs()
                piAgentFiles = extractPlainTarSafely(piAgentTar, runtime.piAgentDir)
                piAgentRestored = true
                logStore.appendHostLog("Auto-restored bundled ~/.pi/agent from archive ($piAgentFiles files).")
            }
        } finally {
            runCatching { bundleDir.deleteRecursively() }
        }

        val result = BundledHostDataRestore(
            workspaceRestored = workspaceRestored,
            workspaceFiles = workspaceFiles,
            piAgentRestored = piAgentRestored,
            piAgentFiles = piAgentFiles,
        )
        return if (result.hasAny) result else null
    }

    private suspend fun extractPlainTarSafely(tarFile: File, destDir: File): Int {
        val destCanon = destDir.canonicalFile
        val destPrefix = destCanon.path.trimEnd(File.separatorChar) + File.separatorChar
        var filesCount = 0
        TarArchiveInputStream(BufferedInputStream(FileInputStream(tarFile), 64 * 1024)).use { tis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = tis.nextEntry ?: break
                if (entry.isSymbolicLink || entry.isLink) continue
                val cleaned = entry.name.replace('\\', '/').trimStart('/')
                if (cleaned.isEmpty()) continue
                val target = File(destCanon, cleaned).canonicalFile
                if (target != destCanon && !target.path.startsWith(destPrefix)) {
                    throw IOException("Blocked unsafe bundled archive entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else if (entry.isFile) {
                    target.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(target), 64 * 1024).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = tis.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    if ((entry.mode and 0x40) != 0) {
                        runCatching { target.setExecutable(true, false) }
                    }
                    filesCount++
                }
            }
        }
        return filesCount
    }

    private fun runPdnInstallArchive(
        alias: String,
        archiveFile: File,
        sha256: String?,
    ) = runtime.operations.run(
        runtime.pdnRuntime.installCustomArchive(alias, archiveFile, sha256),
        createExtractionListener(),
    )

    private fun runPdnRestoreArchive(
        alias: String,
        archiveFile: File,
    ) = runtime.operations.run(
        runtime.pdnRuntime.restore(alias, archiveFile),
        createExtractionListener(),
    )

    private fun createExtractionListener(): PdnListener = object : PdnListener {
        private var lastEmitMs = 0L

        override fun onEvent(event: PdnEvent) {
            val stage = event.stage ?: event.type ?: "extracting"
            val processed = event.current
            val detail = when {
                !event.message.isNullOrBlank() -> event.message!!
                processed != null && processed > 0L -> "%.1f MB".format(processed / (1024.0 * 1024.0))
                else -> ""
            }
            if (stage == "verifying") {
                _state.value = RootfsInstallState.Verifying("Verifying SHA-256...")
            } else {
                val now = System.currentTimeMillis()
                if (processed == null || now - lastEmitMs >= 150L) {
                    lastEmitMs = now
                    _state.value = RootfsInstallState.Extracting(stage, detail)
                }
            }
        }

        override fun onStdout(data: ByteArray) {
            logStore.appendRaw(data)
        }

        override fun onStderr(data: ByteArray) {
            logStore.appendRaw(data)
        }
    }

    private fun cleanupInstanceIfExists(alias: String) {
        val dir = File(runtime.rootfsBaseDir, alias)
        if (!dir.exists() && !Files.isSymbolicLink(dir.toPath())) return
        val removed = runCatching {
            runtime.operations.run(runtime.pdnRuntime.remove(alias), object : PdnListener {}).isSuccess
        }.getOrDefault(false)
        if (!removed && (dir.exists() || Files.isSymbolicLink(dir.toPath()))) {
            deleteTreeNoFollow(dir)
        }
    }

    private fun deleteTreeNoFollow(file: File) {
        val path = file.toPath()
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            runCatching { file.setWritable(true, false) }
            file.listFiles()?.forEach { deleteTreeNoFollow(it) }
        }
        runCatching { Files.deleteIfExists(path) }
    }

    companion object {
        private const val STAGING_INSTANCE_NAME = "debian-pi-next"
        private const val ROLLBACK_INSTANCE_NAME = "debian-pi-rollback"
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
    }
}
