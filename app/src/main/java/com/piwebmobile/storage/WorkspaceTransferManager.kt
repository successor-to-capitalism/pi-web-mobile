// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Private workspace SAF file-exchange bridge (zero `MANAGE_EXTERNAL_STORAGE`).
 *
 * Supports SAF import (files, zip/tar.gz with Zip-Slip protection, recursive folders),
 * SAF/Downloads export (ZIP, tar.gz, single files), and `~/.pi/agent` backup/restore
 * with optional credential exclusion.
 */
package com.piwebmobile.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.piwebmobile.engine.EngineLogStore
import com.piwebmobile.engine.PdnProotRuntime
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
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.json.JSONObject

data class ProotExportOptions(
    val includeWorkspace: Boolean = false,
    val includePiAgent: Boolean = false,
    val includePiAgentCredentials: Boolean = false,
)

sealed interface ProotExportState {
    data object Idle : ProotExportState
    data class Running(val message: String) : ProotExportState
    data class Failed(val message: String) : ProotExportState
}

data class WorkspaceEntryInfo(
    val name: String,
    val file: File,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

data class TransferSummary(
    val title: String,
    val filesCount: Int,
    val bytesProcessed: Long,
    val targetDescription: String,
)

/**
 * Private workspace file bridge adhering strictly to Android SAF (zero MANAGE_EXTERNAL_STORAGE).
 *
 * Supports:
 * - Importing single/multiple files into `filesDir/workspace`
 * - Importing `.zip` / `.tar.gz` / `.tgz` archives with automatic extraction into `/workspace/<name>`
 * - Importing an external SAF folder recursively into `/workspace/<name>`
 * - Exporting any workspace project or file as `.zip`, `.tar.gz`, or raw file via SAF / Downloads
 * - Backing up & restoring `filesDir/pi-agent` (`~/.pi/agent`) with optional credential exclusion
 */
class WorkspaceTransferManager(
    context: Context,
    private val workspaceDir: File,
    private val piAgentDir: File,
    private val logStore: EngineLogStore,
    private val prootRuntime: PdnProotRuntime,
) {
    private val appContext = context.applicationContext

    private val _prootExportState = MutableStateFlow<ProotExportState>(ProotExportState.Idle)
    val prootExportState: StateFlow<ProotExportState> = _prootExportState.asStateFlow()

    fun setProotExportState(state: ProotExportState) {
        _prootExportState.value = state
    }

    suspend fun exportRootfsEnvironment(
        destinationUri: Uri,
        instanceName: String = PdnProotRuntime.ROOTFS_INSTANCE_NAME,
        options: ProotExportOptions = ProotExportOptions(),
        onProgress: (stage: String, processedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
    ): TransferSummary = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        if (!prootRuntime.isRootfsInstalled(instanceName)) {
            throw IOException(s.rootfsMissingBinaries)
        }
        val exportCacheDir = File(appContext.cacheDir, "rootfs-export")
        if (!exportCacheDir.isDirectory && !exportCacheDir.mkdirs()) {
            throw IOException(s.transferCannotWriteExport)
        }
        // Clean up any stale files from previously aborted exports before packing
        exportCacheDir.listFiles()?.forEach { runCatching { it.delete() } }

        val rootfsDir = File(prootRuntime.rootfsBaseDir, instanceName)
        val bundleStageDir = File(rootfsDir, PdnProotRuntime.BUNDLED_HOST_DATA_DIR)
        runCatching { bundleStageDir.deleteRecursively() }

        val tempBackup = File(exportCacheDir, "proot-export-${System.currentTimeMillis()}.tar.gz")
        var lastEmitMs = 0L
        try {
            logStore.appendHostLog(
                "Starting full PRoot environment export (instance=$instanceName, " +
                    "workspace=${options.includeWorkspace}, piAgent=${options.includePiAgent}, " +
                    "creds=${options.includePiAgentCredentials})...",
            )

            // Optionally bundle host-mounted /workspace and/or ~/.pi/agent into a clean
            // `.pi-mobile-export/` staging folder inside the rootfs so `pdn backup` packs
            // everything into one single re-importable `.tar.gz` without double compression.
            if (options.includeWorkspace || options.includePiAgent) {
                onProgress("bundling", 0L, -1L)
                if (!bundleStageDir.mkdirs()) {
                    throw IOException(s.transferCannotWriteExport)
                }
                var workspaceFiles = 0
                var piAgentFiles = 0

                if (options.includeWorkspace) {
                    if (!workspaceDir.isDirectory) workspaceDir.mkdirs()
                    val wsTar = File(bundleStageDir, PdnProotRuntime.BUNDLED_WORKSPACE_TAR)
                    val (count, _) = FileOutputStream(wsTar).use { out ->
                        writePlainTarArchive(
                            source = workspaceDir,
                            outputStream = out,
                            includeRootFolderName = false,
                            filter = { true },
                        )
                    }
                    workspaceFiles = count
                    logStore.appendHostLog("Bundled /workspace into export staging ($count files).")
                }

                if (options.includePiAgent) {
                    if (!piAgentDir.isDirectory) piAgentDir.mkdirs()
                    val agentTar = File(bundleStageDir, PdnProotRuntime.BUNDLED_PI_AGENT_TAR)
                    val (count, _) = FileOutputStream(agentTar).use { out ->
                        writePlainTarArchive(
                            source = piAgentDir,
                            outputStream = out,
                            includeRootFolderName = false,
                            filter = { relPath ->
                                options.includePiAgentCredentials || !isLikelyCredentialPath(relPath)
                            },
                        )
                    }
                    piAgentFiles = count
                    logStore.appendHostLog(
                        "Bundled ~/.pi/agent into export staging ($count files, " +
                            "creds=${options.includePiAgentCredentials}).",
                    )
                }

                val manifestJson = JSONObject()
                    .put("version", 1)
                    .put("includeWorkspace", options.includeWorkspace)
                    .put("workspaceFiles", workspaceFiles)
                    .put("includePiAgent", options.includePiAgent)
                    .put("piAgentFiles", piAgentFiles)
                    .put("includePiAgentCredentials", options.includePiAgent && options.includePiAgentCredentials)
                    .put("exportedAtEpochMs", System.currentTimeMillis())
                File(bundleStageDir, PdnProotRuntime.BUNDLED_MANIFEST_NAME)
                    .writeText(manifestJson.toString(), StandardCharsets.UTF_8)
            }

            onProgress("backing_up", 0L, -1L)

            val builder = prootRuntime.pdnRuntime.backup(instanceName, tempBackup)
            val result = prootRuntime.operations.run(
                builder,
                object : PdnListener {
                    override fun onEvent(event: PdnEvent) {
                        val processed = event.current ?: return
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 150L) {
                            lastEmitMs = now
                            onProgress(event.stage ?: "backing_up", processed, event.total ?: -1L)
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

            // Clean staged bundle from the live rootfs immediately once pdn backup finishes
            runCatching { bundleStageDir.deleteRecursively() }

            if (!result.isSuccess || !tempBackup.isFile) {
                val reason = result.message?.takeIf { it.isNotBlank() }
                    ?: result.code?.takeIf { it.isNotBlank() }
                    ?: "exit=${result.exitCode}"
                throw IOException(fmt(s.transferExportRootfsFailedFmt, "reason" to reason))
            }

            val totalBytes = tempBackup.length()
            onProgress("writing", 0L, totalBytes)

            var copied = 0L
            lastEmitMs = 0L
            val outStream = appContext.contentResolver.openOutputStream(destinationUri, "wt")
                ?: appContext.contentResolver.openOutputStream(destinationUri)
                ?: throw IOException(s.transferCannotWriteExport)

            outStream.use { rawOut ->
                BufferedOutputStream(rawOut, 128 * 1024).use { out ->
                    BufferedInputStream(FileInputStream(tempBackup), 128 * 1024).use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            copied += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 150L || copied >= totalBytes) {
                                lastEmitMs = now
                                onProgress("writing", copied, totalBytes)
                            }
                        }
                    }
                    out.flush()
                }
            }

            logStore.appendHostLog("Exported full PRoot environment '$instanceName' ($totalBytes bytes).")
            TransferSummary(
                title = s.transferExportRootfsTitle,
                filesCount = 1,
                bytesProcessed = totalBytes,
                targetDescription = instanceName,
            )
        } finally {
            runCatching { bundleStageDir.deleteRecursively() }
            runCatching { tempBackup.delete() }
            // Also clean any leftover .pdn-backup-* temporary file if backup was interrupted
            exportCacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    suspend fun listWorkspaceEntries(): List<WorkspaceEntryInfo> = withContext(Dispatchers.IO) {
        if (!workspaceDir.isDirectory) workspaceDir.mkdirs()
        workspaceDir.listFiles()
            .orEmpty()
            .map { file ->
                WorkspaceEntryInfo(
                    name = file.name,
                    file = file,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) directorySizeBytes(file) else file.length(),
                    lastModifiedMs = file.lastModified(),
                )
            }
            .sortedWith(compareByDescending<WorkspaceEntryInfo> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    suspend fun deleteWorkspaceEntry(name: String): Boolean = withContext(Dispatchers.IO) {
        val target = resolveSafeChild(workspaceDir, name)
        val deleted = target.deleteRecursively()
        if (deleted) {
            logStore.appendHostLog("Deleted workspace entry: $name")
        }
        deleted
    }

    /**
     * Imports one or more user-selected SAF files directly into `/workspace`.
     */
    suspend fun importFiles(uris: List<Uri>): TransferSummary = withContext(Dispatchers.IO) {
        if (!workspaceDir.isDirectory) workspaceDir.mkdirs()
        var count = 0
        var bytes = 0L
        for (uri in uris) {
            currentCoroutineContext().ensureActive()
            val displayName = sanitizeName(queryDisplayName(uri) ?: "imported-${System.currentTimeMillis()}")
            val target = uniqueFile(workspaceDir, displayName)
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    bytes += input.copyTo(output, bufferSize = 32 * 1024)
                }
                count++
            } ?: throw IOException("Unable to read selected file: $displayName")
        }
        logStore.appendHostLog("Imported $count file(s) ($bytes bytes) into /workspace")
        TransferSummary(
            title = AppI18n.strings().transferImportFilesTitle,
            filesCount = count,
            bytesProcessed = bytes,
            targetDescription = "/workspace",
        )
    }

    /**
     * Imports a `.zip`, `.tar.gz`, or `.tgz` archive via SAF and extracts it into `/workspace/<archiveName>`.
     */
    suspend fun importArchiveToWorkspace(uri: Uri): TransferSummary = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        if (!workspaceDir.isDirectory) workspaceDir.mkdirs()
        val displayName = sanitizeName(queryDisplayName(uri) ?: "project.zip")
        val lower = displayName.lowercase()
        val folderName = when {
            lower.endsWith(".tar.gz") -> displayName.dropLast(7)
            lower.endsWith(".tgz") -> displayName.dropLast(4)
            lower.endsWith(".zip") -> displayName.dropLast(4)
            else -> throw IOException(fmt(s.transferUnsupportedArchiveFmt, "name" to displayName))
        }.ifBlank { "imported-project" }

        val destDir = uniqueDirectory(workspaceDir, sanitizeName(folderName))
        if (!destDir.mkdirs()) {
            throw IOException(fmt(s.transferCannotCreateDirFmt, "name" to destDir.name))
        }

        val result = try {
            appContext.contentResolver.openInputStream(uri)?.use { raw ->
                when {
                    lower.endsWith(".zip") -> extractZipSafely(raw, destDir)
                    else -> extractTarGzSafely(raw, destDir)
                }
            } ?: throw IOException(fmt(s.transferCannotReadArchiveFmt, "name" to displayName))
        } catch (e: Exception) {
            destDir.deleteRecursively()
            throw e
        }

        logStore.appendHostLog(
            "Extracted archive '$displayName' (${result.first} files, ${result.second} bytes) -> /workspace/${destDir.name}"
        )
        TransferSummary(
            title = s.transferImportArchiveTitle,
            filesCount = result.first,
            bytesProcessed = result.second,
            targetDescription = "/workspace/${destDir.name}",
        )
    }

    /**
     * Recursively copies a user-selected SAF directory tree into `/workspace/<folderName>`.
     */
    suspend fun importFolderTree(treeUri: Uri): TransferSummary = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        if (!workspaceDir.isDirectory) workspaceDir.mkdirs()
        val rootDoc = DocumentFile.fromTreeUri(appContext, treeUri)
            ?: throw IOException(s.transferCannotAccessFolder)
        val baseName = sanitizeName(rootDoc.name ?: "imported-folder")
        val destDir = uniqueDirectory(workspaceDir, baseName)
        if (!destDir.mkdirs()) {
            throw IOException(fmt(s.transferCannotCreateDirFmt, "name" to destDir.name))
        }

        var count = 0
        var bytes = 0L

        suspend fun copyTree(doc: DocumentFile, targetDir: File) {
            for (child in doc.listFiles()) {
                currentCoroutineContext().ensureActive()
                val childName = sanitizeName(child.name ?: continue)
                val dest = resolveSafeChild(targetDir, childName)
                if (child.isDirectory) {
                    if (!dest.isDirectory && !dest.mkdirs()) {
                        throw IOException(fmt(s.transferCannotCreateSubdirFmt, "name" to childName))
                    }
                    copyTree(child, dest)
                } else if (child.isFile) {
                    appContext.contentResolver.openInputStream(child.uri)?.use { input ->
                        FileOutputStream(dest).use { output ->
                            bytes += input.copyTo(output, bufferSize = 32 * 1024)
                        }
                        count++
                    }
                }
            }
        }

        try {
            copyTree(rootDoc, destDir)
        } catch (e: Exception) {
            destDir.deleteRecursively()
            throw e
        }

        logStore.appendHostLog("Imported folder '$baseName' ($count files, $bytes bytes) -> /workspace/${destDir.name}")
        TransferSummary(
            title = s.transferImportFolderTitle,
            filesCount = count,
            bytesProcessed = bytes,
            targetDescription = "/workspace/${destDir.name}",
        )
    }

    /**
     * Exports a workspace entry (file or directory) as a `.zip` archive to a SAF target URI.
     */
    suspend fun exportWorkspaceEntryAsZip(entryName: String, destinationUri: Uri): TransferSummary =
        withContext(Dispatchers.IO) {
            val s = AppI18n.strings()
            val source = resolveSafeChild(workspaceDir, entryName)
            if (!source.exists()) throw IOException(fmt(s.transferEntryNotFoundFmt, "name" to entryName))
            val (files, bytes) = appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
                writeZipArchive(source, out, filter = { true })
            } ?: throw IOException(s.transferCannotWriteExport)
            logStore.appendHostLog("Exported /workspace/$entryName as ZIP ($files files, $bytes bytes)")
            TransferSummary(s.transferExportZipTitle, files, bytes, entryName)
        }

    /**
     * Exports a workspace entry (file or directory) as a `.tar.gz` archive to a SAF target URI.
     */
    suspend fun exportWorkspaceEntryAsTarGz(entryName: String, destinationUri: Uri): TransferSummary =
        withContext(Dispatchers.IO) {
            val s = AppI18n.strings()
            val source = resolveSafeChild(workspaceDir, entryName)
            if (!source.exists()) throw IOException(fmt(s.transferEntryNotFoundFmt, "name" to entryName))
            val (files, bytes) = appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
                writeTarGzArchive(source, out, filter = { true })
            } ?: throw IOException(s.transferCannotWriteExport)
            logStore.appendHostLog("Exported /workspace/$entryName as tar.gz ($files files, $bytes bytes)")
            TransferSummary(s.transferExportTarGzTitle, files, bytes, entryName)
        }

    /**
     * Exports a single file from `/workspace` directly to system `Downloads/`.
     */
    suspend fun exportSingleFileToDownloads(entryName: String): TransferSummary = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        val source = resolveSafeChild(workspaceDir, entryName)
        if (!source.isFile) throw IOException(s.transferSingleFileOnly)
        val bytes = source.length()
        val savedDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, source.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException(s.transferCannotCreateDownloads)
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { it.copyTo(out, 32 * 1024) }
                } ?: throw IOException(s.transferCannotWriteDownloads)
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Downloads/${source.name}"
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dlDir.isDirectory) dlDir.mkdirs()
            val target = uniqueFile(dlDir, source.name)
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output, 32 * 1024) }
            }
            target.absolutePath
        }
        logStore.appendHostLog("Exported single file /workspace/$entryName -> $savedDesc")
        TransferSummary(s.transferExportFileTitle, 1, bytes, savedDesc)
    }

    /**
     * Backs up `filesDir/pi-agent` (`~/.pi/agent`) to a `.tar.gz` via SAF.
     * When [includeCredentials] is false, sensitive auth/key/secret files are skipped.
     */
    suspend fun backupPiAgentConfig(
        destinationUri: Uri,
        includeCredentials: Boolean,
    ): TransferSummary = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        if (!piAgentDir.isDirectory) piAgentDir.mkdirs()
        val (files, bytes) = appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
            writeTarGzArchive(
                source = piAgentDir,
                outputStream = out,
                includeRootFolderName = false,
                filter = { relPath ->
                    includeCredentials || !isLikelyCredentialPath(relPath)
                },
            )
        } ?: throw IOException(s.transferCannotWriteBackup)

        logStore.appendHostLog(
            "Backed up pi-agent config ($files files, $bytes bytes, includeCredentials=$includeCredentials)"
        )
        TransferSummary(
            title = s.transferBackupTitle,
            filesCount = files,
            bytesProcessed = bytes,
            targetDescription = if (includeCredentials) s.transferBackupWithCreds else s.transferBackupNoCreds,
        )
    }

    /**
     * Restores `filesDir/pi-agent` from a `.tar.gz` / `.tgz` / `.zip` backup via SAF.
     * Extracts to a staging directory first to protect existing state on corrupt archives.
     */
    suspend fun restorePiAgentConfig(sourceUri: Uri): TransferSummary = withContext(Dispatchers.IO) {
        val s = AppI18n.strings()
        if (!piAgentDir.isDirectory) piAgentDir.mkdirs()
        val displayName = (queryDisplayName(sourceUri) ?: "backup.tar.gz").lowercase()
        val staging = File(appContext.cacheDir, "pi-agent-restore-${System.currentTimeMillis()}")
        if (!staging.mkdirs()) throw IOException(s.transferCannotCreateStaging)

        try {
            val (files, bytes) = appContext.contentResolver.openInputStream(sourceUri)?.use { raw ->
                if (displayName.endsWith(".zip")) {
                    extractZipSafely(raw, staging)
                } else {
                    extractTarGzSafely(raw, staging)
                }
            } ?: throw IOException(s.transferCannotReadBackup)

            // Copy staged files into piAgentDir (preserving any existing files not overwritten)
            copyDirectoryContents(staging, piAgentDir)
            logStore.appendHostLog("Restored pi-agent config ($files files, $bytes bytes)")
            TransferSummary(
                title = s.transferRestoreTitle,
                filesCount = files,
                bytesProcessed = bytes,
                targetDescription = "/root/.pi/agent",
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    private suspend fun extractZipSafely(input: java.io.InputStream, destDir: File): Pair<Int, Long> {
        var files = 0
        var bytes = 0L
        ZipInputStream(BufferedInputStream(input)).use { zis ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry: ZipEntry = zis.nextEntry ?: break
                val target = resolveSafeArchiveEntry(destDir, entry.name)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        bytes += zis.copyTo(out, bufferSize = 32 * 1024)
                    }
                    files++
                }
                zis.closeEntry()
            }
        }
        return files to bytes
    }

    private suspend fun extractTarGzSafely(input: java.io.InputStream, destDir: File): Pair<Int, Long> {
        var files = 0
        var bytes = 0L
        GzipCompressorInputStream(BufferedInputStream(input)).use { gzis ->
            TarArchiveInputStream(gzis).use { tis ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = tis.nextEntry ?: break
                    if (entry.isSymbolicLink || entry.isLink) continue
                    val target = resolveSafeArchiveEntry(destDir, entry.name)
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else if (entry.isFile) {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out ->
                            bytes += tis.copyTo(out, bufferSize = 32 * 1024)
                        }
                        files++
                    }
                }
            }
        }
        return files to bytes
    }

    private suspend fun writeZipArchive(
        source: File,
        outputStream: OutputStream,
        filter: (String) -> Boolean,
    ): Pair<Int, Long> {
        var files = 0
        var bytes = 0L
        ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
            val baseParent = source.parentFile ?: source
            val entries = collectFiles(source)
            for (file in entries) {
                currentCoroutineContext().ensureActive()
                val relPath = file.relativeTo(baseParent).path.replace('\\', '/')
                if (!filter(relPath)) continue
                val entry = ZipEntry(relPath).apply { time = file.lastModified() }
                zos.putNextEntry(entry)
                FileInputStream(file).use { input ->
                    bytes += input.copyTo(zos, bufferSize = 32 * 1024)
                }
                zos.closeEntry()
                files++
            }
        }
        return files to bytes
    }

    private suspend fun writeTarGzArchive(
        source: File,
        outputStream: OutputStream,
        includeRootFolderName: Boolean = true,
        filter: (String) -> Boolean,
    ): Pair<Int, Long> {
        var files = 0
        var bytes = 0L
        val baseDir = if (includeRootFolderName) (source.parentFile ?: source) else source
        GzipCompressorOutputStream(BufferedOutputStream(outputStream)).use { gzos ->
            TarArchiveOutputStream(gzos).apply {
                setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            }.use { tos ->
                val entries = collectFiles(source)
                for (file in entries) {
                    currentCoroutineContext().ensureActive()
                    val relPath = file.relativeTo(baseDir).path.replace('\\', '/')
                    if (relPath.isEmpty() || !filter(relPath)) continue
                    val tarEntry = TarArchiveEntry(file, relPath)
                    tos.putArchiveEntry(tarEntry)
                    FileInputStream(file).use { input ->
                        bytes += input.copyTo(tos, bufferSize = 32 * 1024)
                    }
                    tos.closeArchiveEntry()
                    files++
                }
                tos.finish()
            }
        }
        return files to bytes
    }

    private suspend fun writePlainTarArchive(
        source: File,
        outputStream: OutputStream,
        includeRootFolderName: Boolean = false,
        filter: (String) -> Boolean,
    ): Pair<Int, Long> {
        var files = 0
        var bytes = 0L
        val baseDir = if (includeRootFolderName) (source.parentFile ?: source) else source
        TarArchiveOutputStream(BufferedOutputStream(outputStream, 64 * 1024)).apply {
            setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
        }.use { tos ->
            val entries = collectRegularFilesNoSymlink(source)
            for (file in entries) {
                currentCoroutineContext().ensureActive()
                val relPath = file.relativeTo(baseDir).path.replace('\\', '/')
                if (relPath.isEmpty() || !filter(relPath)) continue
                val tarEntry = TarArchiveEntry(file, relPath)
                tos.putArchiveEntry(tarEntry)
                FileInputStream(file).use { input ->
                    bytes += input.copyTo(tos, bufferSize = 64 * 1024)
                }
                tos.closeArchiveEntry()
                files++
            }
            tos.finish()
        }
        return files to bytes
    }

    private fun collectRegularFilesNoSymlink(root: File): List<File> {
        if (!root.exists() || Files.isSymbolicLink(root.toPath())) return emptyList()
        if (root.isFile) return listOf(root)
        if (!root.isDirectory) return emptyList()
        val result = mutableListOf<File>()
        fun walk(dir: File) {
            dir.listFiles()?.forEach { child ->
                val path = child.toPath()
                if (Files.isSymbolicLink(path)) return@forEach
                if (child.isDirectory) {
                    walk(child)
                } else if (child.isFile) {
                    result.add(child)
                }
            }
        }
        walk(root)
        return result
    }

    private fun collectFiles(root: File): List<File> {
        if (root.isFile) return listOf(root)
        if (!root.isDirectory) return emptyList()
        val result = mutableListOf<File>()
        root.walkTopDown().forEach { f ->
            if (f.isFile) result.add(f)
        }
        return result
    }

    private fun copyDirectoryContents(fromDir: File, toDir: File) {
        fromDir.walkTopDown().forEach { src ->
            val rel = src.relativeTo(fromDir).path
            if (rel.isEmpty()) return@forEach
            val dest = resolveSafeArchiveEntry(toDir, rel)
            if (src.isDirectory) {
                dest.mkdirs()
            } else if (src.isFile) {
                dest.parentFile?.mkdirs()
                FileInputStream(src).use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output, 32 * 1024) }
                }
            }
        }
    }

    private fun isLikelyCredentialPath(relativePath: String): Boolean {
        val lower = relativePath.lowercase()
        val fileName = lower.substringAfterLast('/')
        return fileName == "auth.json" ||
            fileName == "credentials.json" ||
            fileName == "oauth.json" ||
            fileName.startsWith(".env") ||
            fileName.contains("secret") ||
            fileName.contains("token") ||
            fileName.contains("api_key") ||
            fileName.contains("apikey") ||
            fileName.endsWith(".key") ||
            fileName.endsWith(".pem")
    }

    private fun resolveSafeChild(parent: File, childName: String): File {
        require(childName.isNotBlank() && !childName.contains('/') && !childName.contains('\\') && childName != "." && childName != "..") {
            "Unsafe entry name: $childName"
        }
        val parentCanon = parent.canonicalFile
        val child = File(parentCanon, childName).canonicalFile
        if (child.parentFile != parentCanon) {
            throw IOException("Path traversal blocked: $childName")
        }
        return child
    }

    private fun resolveSafeArchiveEntry(destDir: File, entryName: String): File {
        val cleaned = entryName.replace('\\', '/').trimStart('/')
        val destCanon = destDir.canonicalFile
        val candidate = File(destCanon, cleaned).canonicalFile
        val destPrefix = destCanon.path.trimEnd(File.separatorChar) + File.separatorChar
        if (candidate != destCanon && !candidate.path.startsWith(destPrefix)) {
            throw IOException("Blocked unsafe archive entry (zip-slip): $entryName")
        }
        return candidate
    }

    private fun directorySizeBytes(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }

    private fun queryDisplayName(uri: Uri): String? {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun sanitizeName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "unnamed" }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$i$ext")
            i++
        }
        return candidate
    }

    private fun uniqueDirectory(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${name}_$i")
            i++
        }
        return candidate
    }
}
