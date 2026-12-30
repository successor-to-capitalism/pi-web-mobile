package com.piwebmobile.engine

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.piwebmobile.data.InstalledRootfsMeta
import com.piwebmobile.data.PreferencesStore
import id.or.oo.pr.engine.PdnEvent
import id.or.oo.pr.engine.PdnListener
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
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

/**
 * Handles Rootfs lifecycle:
 * - Fetch GitHub Releases manifest.json
 * - Resumable HTTP Range download of rootfs-arm64.tar.xz
 * - Local SAF .tar.xz import
 * - SHA-256 verification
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

            val meta = installVerifiedArchive(
                archiveFile = archiveFile,
                expectedSha256 = manifest.sha256.lowercase(),
                rootfsVersion = manifest.rootfsVersion,
                onBeforeSwapStopEngine = onBeforeSwapStopEngine,
            )

            // Reclaim archive cache space after successful install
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
     * Offline installation or atomic update from a user-selected SAF URI (.tar.xz).
     */
    suspend fun installOrUpdateFromSafUri(
        uri: Uri,
        expectedSha256: String? = null,
        onBeforeSwapStopEngine: suspend () -> Unit = {},
    ): InstalledRootfsMeta = withContext(Dispatchers.IO) {
        try {
            if (!downloadCacheDir.isDirectory) downloadCacheDir.mkdirs()
            val stagedArchive = File(downloadCacheDir, "local-import.tar.xz")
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

            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (!expectedSha256.isNullOrBlank() && !expectedSha256.equals(actualSha256, ignoreCase = true)) {
                stagedArchive.delete()
                throw IOException("SHA-256 mismatch: expected $expectedSha256, got $actualSha256")
            }

            val meta = installVerifiedArchive(
                archiveFile = stagedArchive,
                expectedSha256 = actualSha256,
                rootfsVersion = "local-${actualSha256.take(8)}",
                onBeforeSwapStopEngine = onBeforeSwapStopEngine,
            )
            runCatching { stagedArchive.delete() }
            _state.value = RootfsInstallState.Ready(meta)
            meta
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            logStore.appendHostLog("Local rootfs import failed: $msg")
            _state.value = RootfsInstallState.Failed(msg)
            throw e
        }
    }

    private suspend fun downloadWithResume(manifest: RootfsManifest): File {
        if (!downloadCacheDir.isDirectory && !downloadCacheDir.mkdirs()) {
            throw IOException("Cannot create download cache directory")
        }
        val target = File(downloadCacheDir, "rootfs-${manifest.sha256.lowercase().take(16)}.tar.xz")
        // Remove stale partial files for older versions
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
                // Local cache invalid for Range; restart cleanly once.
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
     * Installs a verified .tar.xz via pdn-engine's native libarchive extractor:
     * - First-time install: extracts directly to `debian-pi`
     * - Upgrade: extracts to `debian-pi-next`, smoke-tests it, stops engine, atomically swaps
     *   with `debian-pi-rollback` fallback on failure, never touching `workspace` or `pi-agent`.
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

        // Clean leftover staging or rollback instances from previously interrupted runs
        cleanupInstanceIfExists(STAGING_INSTANCE_NAME)
        cleanupInstanceIfExists(ROLLBACK_INSTANCE_NAME)

        _state.value = RootfsInstallState.Extracting("extracting", "Extracting ARM64 Debian rootfs...")
        logStore.appendHostLog("Extracting rootfs into instance '$stagingAlias'...")

        val installResult = runtime.operations.run(
            runtime.pdnRuntime.installCustomArchive(stagingAlias, archiveFile, expectedSha256),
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
