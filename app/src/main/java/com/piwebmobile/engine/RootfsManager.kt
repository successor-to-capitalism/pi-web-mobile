/**
 * Rootfs installation, verification, and atomic upgrade manager.
 *
 * Performance optimizations:
 * - Online downloads delegate SHA-256 verification directly to native C `pdn` (single pass, no redundant Java hash).
 * - Local SAF imports stream `.tar.zst`/`.tar.xz`/`.tar.gz`/`.tar` directly into `pdn install custom --archive -`
 *   (zero intermediate full-file disk copy, saving half the I/O and temp space).
 * - Falls back to streaming `org.tukaani.xz.XZInputStream` -> `pdn --archive -` if native libarchive hits `archive_corrupt`.
 * - Upgrades atomically via `debian-pi-next` staging + disk integrity check + `debian-pi-rollback`.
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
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
import org.tukaani.xz.XZInputStream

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
    XZ,
    GZIP,
    ZSTD,
    TAR,
    UNKNOWN,
}

private data class StreamInstallOutcome(
    val exitCode: Int,
    val sha256Hex: String,
    val stderrText: String,
) {
    val isSuccess: Boolean get() = exitCode == 0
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
            val prepared = prepareSupportedArchive(archiveFile, manifest.sha256.lowercase())
            val meta = try {
                installVerifiedArchiveFile(
                    archiveFile = prepared.file,
                    expectedSha256 = prepared.sha256,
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
     * (.tar.zst / .tar.xz / .tar.gz / .tar).
     *
     * Streams bytes straight from SAF into `pdn install custom --archive -`, eliminating
     * the redundant full-file copy to `cacheDir` and cutting flash I/O in half.
     */
    suspend fun installOrUpdateFromSafUri(
        uri: Uri,
        expectedSha256: String? = null,
        onBeforeSwapStopEngine: suspend () -> Unit = {},
    ): InstalledRootfsMeta = withContext(Dispatchers.IO) {
        try {
            runtime.ensureHostDirectories()
            val totalSize = queryUriSizeBytes(uri)

            // Peek first 512 bytes to validate archive magic before spawning pdn
            val head = ByteArray(512)
            val headLen = appContext.contentResolver.openInputStream(uri)?.use { input ->
                readUpTo(input, head)
            } ?: throw IOException("Unable to open selected archive URI")

            val kind = detectArchiveKindFromHeader(head, headLen)
            logStore.appendHostLog("Detected local SAF archive format: $kind (size=$totalSize bytes)")
            if (kind == DetectedArchiveKind.UNKNOWN) {
                val preview = formatHeaderDiagnostic(head, headLen)
                throw IOException(
                    fmt(
                        AppI18n.strings().rootfsUnsupportedFormatFmt,
                        "size" to (if (totalSize >= 0) totalSize else headLen.toLong()),
                        "preview" to preview,
                    )
                )
            }

            val existingRootfs = runtime.defaultRootfsDir.isDirectory
            val stagingAlias = if (existingRootfs) STAGING_INSTANCE_NAME else PdnProotRuntime.ROOTFS_INSTANCE_NAME
            cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
            cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)

            logStore.appendHostLog("Streaming local $kind archive directly into pdn instance '$stagingAlias'...")
            var outcome = appContext.contentResolver.openInputStream(uri)?.use { input ->
                streamArchiveToPdnInstall(
                    alias = stagingAlias,
                    input = BufferedInputStream(input, 64 * 1024),
                    totalBytes = totalSize,
                    expectedSha256 = expectedSha256,
                )
            } ?: throw IOException("Unable to open selected archive URI")

            if (!outcome.isSuccess &&
                kind == DetectedArchiveKind.XZ &&
                outcome.stderrText.contains("archive_corrupt", ignoreCase = true)
            ) {
                logStore.appendHostLog(
                    "Native XZ extraction reported archive_corrupt; streaming XZInputStream -> plain tar into pdn..."
                )
                cleanupInstanceIfExists(stagingAlias)
                _state.value = RootfsInstallState.Extracting("decompressing-xz", AppI18n.strings().rootfsDecompressingXz)
                outcome = appContext.contentResolver.openInputStream(uri)?.use { raw ->
                    XZInputStream(BufferedInputStream(raw, 64 * 1024)).use { xzis ->
                        streamArchiveToPdnInstall(
                            alias = stagingAlias,
                            input = xzis,
                            totalBytes = -1L,
                            expectedSha256 = null,
                        )
                    }
                } ?: throw IOException("Unable to reopen selected XZ archive URI")
            }

            if (!outcome.isSuccess) {
                cleanupInstanceIfExists(stagingAlias)
                val errDetail = outcome.stderrText.lines().lastOrNull { it.isNotBlank() }
                    ?: "exit=${outcome.exitCode}"
                throw IOException("Rootfs extraction failed: $errDetail")
            }

            val finalSha = expectedSha256?.lowercase()?.takeIf { it.isNotBlank() } ?: outcome.sha256Hex
            val meta = finalizeStagedRootfs(
                stagingAlias = stagingAlias,
                existingRootfs = existingRootfs,
                expectedSha256 = finalSha,
                rootfsVersion = "local-${finalSha.take(8)}",
                onBeforeSwapStopEngine = onBeforeSwapStopEngine,
            )
            _state.value = RootfsInstallState.Ready(meta)
            meta
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            logStore.appendHostLog("Local rootfs import failed: $msg")
            _state.value = RootfsInstallState.Failed(msg)
            throw e
        }
    }

    private suspend fun streamArchiveToPdnInstall(
        alias: String,
        input: InputStream,
        totalBytes: Long,
        expectedSha256: String?,
    ): StreamInstallOutcome {
        val builder = runtime.pdnRuntime.installCustomFromStdin(alias, expectedSha256)
        val process = builder.start()
        val stderrBuf = ByteArrayOutputStream()

        val stdoutThread = Thread({
            val buf = ByteArray(4096)
            try {
                val stream = process.inputStream
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    val chunk = buf.copyOf(n)
                    logStore.appendRaw(chunk)
                    val text = String(chunk, StandardCharsets.UTF_8)
                    when {
                        text.contains("Extracting rootfs", ignoreCase = true) ->
                            _state.value = RootfsInstallState.Extracting("extracting", "Extracting ARM64 Debian rootfs...")

                        text.contains("Verifying SHA256", ignoreCase = true) ||
                            text.contains("Computing SHA256", ignoreCase = true) ->
                            _state.value = RootfsInstallState.Verifying("Verifying SHA-256...")
                    }
                }
            } catch (_: Throwable) {
            }
        }, "pdn-stream-stdout").apply {
            isDaemon = true
            start()
        }

        val stderrThread = Thread({
            val buf = ByteArray(4096)
            try {
                val stream = process.errorStream
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    stderrBuf.write(buf, 0, n)
                    logStore.appendRaw(buf.copyOf(n))
                }
            } catch (_: Throwable) {
            }
        }, "pdn-stream-stderr").apply {
            isDaemon = true
            start()
        }

        val digest = MessageDigest.getInstance("SHA-256")
        var streamed = 0L
        var lastEmit = 0L

        try {
            BufferedOutputStream(process.outputStream, 64 * 1024).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val r = input.read(buf)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    digest.update(buf, 0, r)
                    streamed += r
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= 120L) {
                        _state.value = RootfsInstallState.Downloading(streamed, totalBytes, resumed = false)
                        lastEmit = now
                    }
                }
                out.flush()
            }
            _state.value = RootfsInstallState.Extracting("extracting", "Extracting ARM64 Debian rootfs...")

            val exitCode = process.waitFor()
            stdoutThread.join(2_000L)
            stderrThread.join(2_000L)

            val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
            return StreamInstallOutcome(
                exitCode = exitCode,
                sha256Hex = shaHex,
                stderrText = stderrBuf.toString(StandardCharsets.UTF_8),
            )
        } catch (t: Throwable) {
            runCatching { process.destroyForcibly() }
            throw t
        }
    }

    private data class PreparedArchive(
        val file: File,
        val sha256: String,
        val kind: DetectedArchiveKind,
    )

    private fun prepareSupportedArchive(
        sourceFile: File,
        sourceSha256: String,
    ): PreparedArchive {
        val kind = detectArchiveKind(sourceFile)
        logStore.appendHostLog("Detected archive format: $kind (size=${sourceFile.length()} bytes)")

        return when (kind) {
            DetectedArchiveKind.XZ,
            DetectedArchiveKind.GZIP,
            DetectedArchiveKind.ZSTD,
            DetectedArchiveKind.TAR,
            -> PreparedArchive(file = sourceFile, sha256 = sourceSha256, kind = kind)

            DetectedArchiveKind.UNKNOWN -> {
                val preview = readHeaderDiagnostic(sourceFile)
                throw IOException(
                    fmt(
                        AppI18n.strings().rootfsUnsupportedFormatFmt,
                        "size" to sourceFile.length(),
                        "preview" to preview,
                    )
                )
            }
        }
    }

    private fun detectArchiveKind(file: File): DetectedArchiveKind {
        if (!file.isFile || file.length() < 6L) return DetectedArchiveKind.UNKNOWN
        val head = ByteArray(512)
        val n = FileInputStream(file).use { readUpTo(it, head) }
        return detectArchiveKindFromHeader(head, n)
    }

    private fun detectArchiveKindFromHeader(head: ByteArray, n: Int): DetectedArchiveKind {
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
        val buf = ByteArray(24)
        val n = runCatching { FileInputStream(file).use { readUpTo(it, buf) } }.getOrDefault(0)
        return formatHeaderDiagnostic(buf, n)
    }

    private fun formatHeaderDiagnostic(buf: ByteArray, n: Int): String {
        val s = AppI18n.strings()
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
            else "Starting rootfs download (${manifest.sizeBytes} bytes)"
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

    private suspend fun installVerifiedArchiveFile(
        archiveFile: File,
        expectedSha256: String,
        rootfsVersion: String,
        manifestNodeVersion: String = "",
        manifestPiWebVersion: String = "",
        onBeforeSwapStopEngine: suspend () -> Unit,
    ): InstalledRootfsMeta {
        runtime.ensureHostDirectories()

        val existingRootfs = runtime.defaultRootfsDir.isDirectory
        val stagingAlias = if (existingRootfs) STAGING_INSTANCE_NAME else PdnProotRuntime.ROOTFS_INSTANCE_NAME

        cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
        cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)

        _state.value = RootfsInstallState.Extracting("extracting", "Extracting ARM64 Debian rootfs...")
        logStore.appendHostLog("Verifying & extracting rootfs into instance '$stagingAlias'...")

        var installResult = runPdnInstallArchive(stagingAlias, archiveFile, expectedSha256)

        if (!installResult.isSuccess &&
            installResult.code == "archive_corrupt" &&
            detectArchiveKind(archiveFile) == DetectedArchiveKind.XZ
        ) {
            logStore.appendHostLog(
                "Native XZ extraction reported archive_corrupt (${installResult.message}); " +
                    "streaming XZInputStream -> plain tar into pdn..."
            )
            cleanupInstanceIfExists(stagingAlias)
            _state.value = RootfsInstallState.Extracting("decompressing-xz", AppI18n.strings().rootfsDecompressingXz)
            val fallbackOutcome = XZInputStream(BufferedInputStream(FileInputStream(archiveFile), 64 * 1024)).use { xzis ->
                streamArchiveToPdnInstall(
                    alias = stagingAlias,
                    input = xzis,
                    totalBytes = -1L,
                    expectedSha256 = null,
                )
            }
            if (!fallbackOutcome.isSuccess) {
                cleanupInstanceIfExists(stagingAlias)
                throw IOException("Rootfs XZ fallback extraction failed (exit=${fallbackOutcome.exitCode})")
            }
        } else if (!installResult.isSuccess) {
            cleanupInstanceIfExists(stagingAlias)
            throw IOException(
                "Rootfs extraction failed (${installResult.code}): ${installResult.message}"
            )
        }

        return finalizeStagedRootfs(
            stagingAlias = stagingAlias,
            existingRootfs = existingRootfs,
            expectedSha256 = expectedSha256,
            rootfsVersion = rootfsVersion,
            manifestNodeVersion = manifestNodeVersion,
            manifestPiWebVersion = manifestPiWebVersion,
            onBeforeSwapStopEngine = onBeforeSwapStopEngine,
        )
    }

    private suspend fun finalizeStagedRootfs(
        stagingAlias: String,
        existingRootfs: Boolean,
        expectedSha256: String,
        rootfsVersion: String,
        manifestNodeVersion: String = "",
        manifestPiWebVersion: String = "",
        onBeforeSwapStopEngine: suspend () -> Unit,
    ): InstalledRootfsMeta {
        if (!runtime.isRootfsInstalled(stagingAlias)) {
            cleanupInstanceIfExists(stagingAlias)
            throw IOException(AppI18n.strings().rootfsMissingBinaries)
        }

        runtime.ensureGuestNetworkFiles(stagingAlias)
        val detectedNodeVersion = runtime.readInstalledNodeVersion(stagingAlias)
            .ifBlank { manifestNodeVersion }
        val detectedPiWebVersion = runtime.readInstalledPiWebVersion(stagingAlias)
            .ifBlank { manifestPiWebVersion }
        logStore.appendHostLog(
            "Rootfs files verified on disk (Node=${detectedNodeVersion.ifBlank { "unknown" }}, " +
                "pi-web=${detectedPiWebVersion.ifBlank { "unknown" }})."
        )

        if (existingRootfs) {
            logStore.appendHostLog("Stopping running engine for atomic rootfs swap...")
            onBeforeSwapStopEngine()

            val backupResult = runtime.operations.run(
                runtime.pdnRuntime.rename(PdnProotRuntime.ROOTFS_INSTANCE_NAME, ROLLBACK_INSTANCE_NAME),
                object : PdnListener {},
            )
            if (!backupResult.isSuccess) {
                cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
                throw IOException("Failed to stage rollback backup: ${backupResult.message}")
            }

            val promoteResult = runtime.operations.run(
                runtime.pdnRuntime.rename(STAGING_INSTANCE_NAME, PdnProotRuntime.ROOTFS_INSTANCE_NAME),
                object : PdnListener {},
            )
            if (!promoteResult.isSuccess) {
                logStore.appendHostLog("Swap failed; rolling back previous rootfs...")
                runtime.operations.run(
                    runtime.pdnRuntime.rename(ROLLBACK_INSTANCE_NAME, PdnProotRuntime.ROOTFS_INSTANCE_NAME),
                    object : PdnListener {},
                )
                cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
                throw IOException("Atomic rootfs swap failed (rolled back): ${promoteResult.message}")
            }

            cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)
            runtime.ensureGuestNetworkFiles(PdnProotRuntime.ROOTFS_INSTANCE_NAME)
        }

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

    private fun runPdnInstallArchive(
        alias: String,
        archiveFile: File,
        sha256: String,
    ) = runtime.operations.run(
        runtime.pdnRuntime.installCustomArchive(alias, archiveFile, sha256),
        object : PdnListener {
            override fun onEvent(event: PdnEvent) {
                val stage = event.stage ?: event.type ?: "extracting"
                val detail = event.message ?: ""
                if (stage == "verifying") {
                    _state.value = RootfsInstallState.Verifying("Verifying SHA-256...")
                } else {
                    _state.value = RootfsInstallState.Extracting(stage, detail)
                }
            }

            override fun onStdout(data: ByteArray) {
                logStore.appendRaw(data)
            }

            override fun onStderr(data: ByteArray) {
                logStore.appendRaw(data)
            }
        },
    )

    private fun cleanupInstanceIfExists(alias: String) {
        val dir = File(runtime.rootfsBaseDir, alias)
        if (!dir.exists()) return
        val removed = runCatching {
            runtime.operations.run(runtime.pdnRuntime.remove(alias), object : PdnListener {}).isSuccess
        }.getOrDefault(false)
        if (!removed && dir.exists()) {
            dir.deleteRecursively()
        }
    }

    companion object {
        private const val STAGING_INSTANCE_NAME = "debian-pi-next"
        private const val ROLLBACK_INSTANCE_NAME = "debian-pi-rollback"
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
    }
}
