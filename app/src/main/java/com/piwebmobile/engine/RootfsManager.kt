/**
 * Rootfs installation, verification, and atomic upgrade manager.
 *
 * Key responsibilities:
 * - Fetches `manifest.json`, resumes downloads via HTTP `Range`, and verifies SHA-256.
 * - Supports local SAF `.tar.xz`/`.tar.gz`/`.tar` as well as GitHub Actions artifact `.zip` auto-unwrapping.
 * - Falls back to `org.tukaani.xz.XZInputStream` -> plain tar if native libarchive hits `archive_corrupt`.
 * - Upgrades atomically via `debian-pi-next` staging + smoke test + `debian-pi-rollback`.
 */
package com.piwebmobile.engine

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.piwebmobile.data.InstalledRootfsMeta
import com.piwebmobile.data.PreferencesStore
import id.or.oo.pr.engine.PdnEvent
import id.or.oo.pr.engine.PdnListener
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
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
    data class SmokeTesting(val message: String = "Running node & pi-web smoke test...") : RootfsInstallState
    data class Ready(val meta: InstalledRootfsMeta) : RootfsInstallState
    data class Failed(val message: String) : RootfsInstallState
}

private enum class DetectedArchiveKind {
    XZ,
    GZIP,
    ZSTD,
    TAR,
    ZIP,
    UNKNOWN,
}

/**
 * Handles Rootfs lifecycle:
 * - Fetch GitHub Releases manifest.json
 * - Resumable HTTP Range download of rootfs-arm64.tar.xz
 * - Local SAF .tar.xz / GitHub Actions artifact .zip import
 * - SHA-256 verification & magic-byte validation
 * - Atomic install / atomic upgrade with rollback while preserving workspace & pi-agent
 */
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
     * Caller should stop EngineService before calling when updating an existing rootfs.
     */
    suspend fun installOrUpdateFromManifest(
        manifestUrl: String,
        onBeforeSwapStopEngine: suspend () -> Unit = {},
    ): InstalledRootfsMeta = withContext(Dispatchers.IO) {
        try {
            val manifest = fetchManifest(manifestUrl)
            preferencesStore.setManifestUrl(manifestUrl)

            val archiveFile = downloadWithResume(manifest)
            verifySha256(archiveFile, manifest.sha256)

            val prepared = prepareSupportedArchive(archiveFile, manifest.sha256.lowercase())
            val meta = installVerifiedArchive(
                archiveFile = prepared.file,
                expectedSha256 = prepared.sha256,
                rootfsVersion = manifest.rootfsVersion,
                onBeforeSwapStopEngine = onBeforeSwapStopEngine,
            )

            runCatching { archiveFile.delete() }
            if (prepared.file != archiveFile) {
                runCatching { prepared.file.delete() }
            }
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
     * (.tar.xz / .tar.gz / .tar, or a GitHub Actions Artifact .zip containing rootfs-arm64.tar.xz).
     */
    suspend fun installOrUpdateFromSafUri(
        uri: Uri,
        expectedSha256: String? = null,
        onBeforeSwapStopEngine: suspend () -> Unit = {},
    ): InstalledRootfsMeta = withContext(Dispatchers.IO) {
        var rawStaged: File? = null
        var preparedFile: File? = null
        try {
            if (!downloadCacheDir.isDirectory) downloadCacheDir.mkdirs()
            val stagedArchive = File(downloadCacheDir, "local-import.bin")
            rawStaged = stagedArchive
            _state.value = RootfsInstallState.Downloading(0L, -1L, resumed = false)
            logStore.appendHostLog("Copying local rootfs archive from SAF URI...")

            var copied = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(stagedArchive).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        copied += read
                        _state.value = RootfsInstallState.Downloading(copied, -1L, resumed = false)
                    }
                }
            } ?: throw IOException("Unable to open selected archive URI")

            val rawSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (!expectedSha256.isNullOrBlank() && !expectedSha256.equals(rawSha256, ignoreCase = true)) {
                throw IOException("SHA-256 mismatch: expected $expectedSha256, got $rawSha256")
            }

            val prepared = prepareSupportedArchive(stagedArchive, rawSha256)
            preparedFile = prepared.file

            val meta = installVerifiedArchive(
                archiveFile = prepared.file,
                expectedSha256 = prepared.sha256,
                rootfsVersion = prepared.manifest?.rootfsVersion ?: "local-${prepared.sha256.take(8)}",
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
            rawStaged?.let { runCatching { it.delete() } }
            if (preparedFile != null && preparedFile != rawStaged) {
                runCatching { preparedFile.delete() }
            }
        }
    }

    private data class PreparedArchive(
        val file: File,
        val sha256: String,
        val kind: DetectedArchiveKind,
        val manifest: RootfsManifest? = null,
    )

    private suspend fun prepareSupportedArchive(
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

            DetectedArchiveKind.ZIP -> {
                _state.value = RootfsInstallState.Extracting("unpacking-zip", "检测到 ZIP 包，正在提取内置 rootfs...")
                logStore.appendHostLog("ZIP archive detected (e.g., GitHub Actions artifact); extracting inner rootfs tar...")
                unwrapRootfsFromZip(sourceFile)
            }

            DetectedArchiveKind.UNKNOWN -> {
                val preview = readHeaderDiagnostic(sourceFile)
                throw IOException(
                    "无法识别的 Rootfs 文件格式（大小 ${sourceFile.length()} 字节，$preview）。" +
                        "请确保选择的是 rootfs-arm64.tar.xz 或从 GitHub Actions 下载的完整产物 ZIP。"
                )
            }
        }
    }

    private suspend fun unwrapRootfsFromZip(zipFile: File): PreparedArchive {
        val innerTar = File(downloadCacheDir, "unwrapped-rootfs.tar.archive")
        if (innerTar.exists()) innerTar.delete()

        var foundRootfsName: String? = null
        var innerManifest: RootfsManifest? = null
        val digest = MessageDigest.getInstance("SHA-256")

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val name = entry.name.substringAfterLast('/')
                    val lower = name.lowercase()
                    when {
                        lower.endsWith(".tar.xz") || lower.endsWith(".tar.gz") ||
                            lower.endsWith(".tgz") || lower.endsWith(".tar.zst") ||
                            lower.endsWith(".tar") -> {
                            if (foundRootfsName == null) {
                                foundRootfsName = name
                                _state.value = RootfsInstallState.Extracting("unpacking-zip", "正在从 ZIP 提取 $name...")
                                FileOutputStream(innerTar).use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val r = zis.read(buf)
                                        if (r <= 0) break
                                        out.write(buf, 0, r)
                                        digest.update(buf, 0, r)
                                    }
                                }
                            }
                        }

                        lower == "manifest.json" -> {
                            val bytes = zis.readBytes()
                            innerManifest = runCatching {
                                json.decodeFromString<RootfsManifest>(String(bytes, Charsets.UTF_8))
                            }.getOrNull()
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        if (foundRootfsName == null || !innerTar.isFile || innerTar.length() == 0L) {
            innerTar.delete()
            throw IOException(
                "所选文件是 ZIP 压缩包，但其中未包含 rootfs-arm64.tar.xz（或 .tar.gz/.tar）。"
            )
        }

        val innerSha256 = digest.digest().joinToString("") { "%02x".format(it) }
        if (innerManifest != null && !innerManifest!!.sha256.equals(innerSha256, ignoreCase = true)) {
            innerTar.delete()
            throw IOException("ZIP 内 rootfs SHA-256 校验失败：期望 ${innerManifest!!.sha256}，实际 $innerSha256")
        }

        val innerKind = detectArchiveKind(innerTar)
        if (innerKind == DetectedArchiveKind.UNKNOWN) {
            val diag = readHeaderDiagnostic(innerTar)
            innerTar.delete()
            throw IOException("从 ZIP 提取的文件 ($foundRootfsName) 格式无效（$diag）")
        }

        logStore.appendHostLog("Extracted '$foundRootfsName' ($innerKind, ${innerTar.length()} bytes) from ZIP.")
        return PreparedArchive(
            file = innerTar,
            sha256 = innerSha256,
            kind = innerKind,
            manifest = innerManifest,
        )
    }

    private fun detectArchiveKind(file: File): DetectedArchiveKind {
        if (!file.isFile || file.length() < 6L) return DetectedArchiveKind.UNKNOWN
        val head = ByteArray(512)
        val n = FileInputStream(file).use { it.read(head) }
        if (n < 6) return DetectedArchiveKind.UNKNOWN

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
        // ZSTD: 28 B5 2F FD
        if (head[0] == 0x28.toByte() && head[1] == 0xB5.toByte() &&
            head[2] == 0x2F.toByte() && head[3] == 0xFD.toByte()
        ) {
            return DetectedArchiveKind.ZSTD
        }
        // ZIP: 50 4B 03 04 (or 50 4B 05 06)
        if (head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
            (head[2] == 0x03.toByte() || head[2] == 0x05.toByte())
        ) {
            return DetectedArchiveKind.ZIP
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
        val n = runCatching { FileInputStream(file).use { it.read(buf) } }.getOrDefault(0)
        if (n <= 0) return "空文件"
        val hex = buf.take(n.coerceAtMost(12)).joinToString(" ") { "%02X".format(it) }
        val ascii = buf.take(n).map { b ->
            val c = b.toInt() and 0xFF
            if (c in 32..126) c.toChar() else '.'
        }.joinToString("")
        return "文件头 HEX=[$hex] ASCII=\"$ascii\""
    }

    private suspend fun downloadWithResume(manifest: RootfsManifest): File {
        if (!downloadCacheDir.isDirectory && !downloadCacheDir.mkdirs()) {
            throw IOException("Cannot create download cache directory")
        }
        val target = File(downloadCacheDir, "rootfs-${manifest.sha256.lowercase().take(16)}.tar.xz")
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
        input: java.io.InputStream,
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

    private suspend fun verifySha256(file: File, expectedSha256: String) {
        _state.value = RootfsInstallState.Verifying("Verifying SHA-256...")
        logStore.appendHostLog("Verifying SHA-256 of ${file.name}...")
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            file.delete()
            throw IOException("SHA-256 verification failed! Expected $expectedSha256, got $actual")
        }
        logStore.appendHostLog("SHA-256 verified OK (${actual.take(12)}...)")
    }

    /**
     * Installs a verified archive via pdn-engine's native libarchive extractor.
     * If `pdn` fails with `archive_corrupt` on an XZ archive, falls back to decompressing
     * `.tar.xz` -> `.tar` via Java `org.tukaani.xz.XZInputStream` and retries extraction once.
     */
    private suspend fun installVerifiedArchive(
        archiveFile: File,
        expectedSha256: String,
        rootfsVersion: String,
        onBeforeSwapStopEngine: suspend () -> Unit,
    ): InstalledRootfsMeta {
        runtime.ensureHostDirectories()

        val existingRootfs = runtime.defaultRootfsDir.isDirectory
        val stagingAlias = if (existingRootfs) STAGING_INSTANCE_NAME else PdnProotRuntime.ROOTFS_INSTANCE_NAME

        cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
        cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)

        _state.value = RootfsInstallState.Extracting("extracting", "Extracting ARM64 Debian rootfs...")
        logStore.appendHostLog("Extracting rootfs into instance '$stagingAlias'...")

        var installResult = runPdnInstallArchive(stagingAlias, archiveFile, expectedSha256)

        if (!installResult.isSuccess &&
            installResult.code == "archive_corrupt" &&
            detectArchiveKind(archiveFile) == DetectedArchiveKind.XZ
        ) {
            logStore.appendHostLog(
                "Native XZ extraction reported archive_corrupt (${installResult.message}); " +
                    "falling back to XZInputStream -> plain tar..."
            )
            cleanupInstanceIfExists(stagingAlias)
            _state.value = RootfsInstallState.Extracting("decompressing-xz", "使用 XZInputStream 预解压 .tar.xz...")
            val plainTar = File(downloadCacheDir, "fallback-rootfs.tar")
            try {
                val tarSha = decompressXzToPlainTar(archiveFile, plainTar)
                _state.value = RootfsInstallState.Extracting("extracting", "Extracting plain tar rootfs...")
                installResult = runPdnInstallArchive(stagingAlias, plainTar, tarSha)
            } finally {
                runCatching { plainTar.delete() }
            }
        }

        if (!installResult.isSuccess) {
            cleanupInstanceIfExists(stagingAlias)
            throw IOException(
                "Rootfs extraction failed (${installResult.code}): ${installResult.message}"
            )
        }

        runtime.ensureGuestNetworkFiles(stagingAlias)

        _state.value = RootfsInstallState.SmokeTesting()
        logStore.appendHostLog("Running smoke test (node -v && pi-web version) in '$stagingAlias'...")
        val smoke = runtime.runSmokeTest(stagingAlias)
        if (!smoke.success) {
            cleanupInstanceIfExists(stagingAlias)
            throw IOException("Rootfs smoke test failed: ${smoke.errorMessage}")
        }
        logStore.appendHostLog("Smoke test passed: Node ${smoke.nodeVersion}, pi-web ${smoke.piWebVersion}")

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
            piWebVersion = smoke.piWebVersion,
            nodeVersion = smoke.nodeVersion,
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
                _state.value = RootfsInstallState.Extracting(stage, detail)
            }

            override fun onStdout(data: ByteArray) {
                logStore.appendRaw(data)
            }

            override fun onStderr(data: ByteArray) {
                logStore.appendRaw(data)
            }
        },
    )

    private suspend fun decompressXzToPlainTar(xzFile: File, tarOut: File): String {
        if (tarOut.exists()) tarOut.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        XZInputStream(BufferedInputStream(FileInputStream(xzFile))).use { xzis ->
            BufferedOutputStream(FileOutputStream(tarOut)).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val r = xzis.read(buf)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    digest.update(buf, 0, r)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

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
