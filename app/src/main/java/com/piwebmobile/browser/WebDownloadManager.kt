// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Exports GeckoView `onExternalResponse` downloads into Android `Downloads/`
 * (`MediaStore.Downloads` on API 29+ or public directory on API 28), attaching Basic Auth
 * automatically if an HTTP fallback fetch targets `127.0.0.1:30141`.
 */
package com.piwebmobile.browser

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.URLUtil
import com.piwebmobile.BuildConfig
import com.piwebmobile.engine.AuthSecretManager
import com.piwebmobile.engine.EngineLogStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.mozilla.geckoview.WebResponse

sealed interface DownloadEvent {
    data class Started(val fileName: String) : DownloadEvent
    data class Completed(val fileName: String, val locationDescription: String) : DownloadEvent
    data class Failed(val fileName: String, val reason: String) : DownloadEvent
}

/**
 * Exports GeckoView external download responses into Android's system Downloads collection
 * (MediaStore.Downloads on API 29+, Environment.DIRECTORY_DOWNLOADS on API 28),
 * preserving authenticated streams or attaching Basic Auth for local 127.0.0.1:30141 fallback.
 */
class WebDownloadManager(
    context: Context,
    private val authSecretManager: AuthSecretManager,
    private val logStore: EngineLogStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _events = MutableSharedFlow<DownloadEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    fun enqueueFromWebResponse(response: WebResponse) {
        val headersLower = response.headers.entries.associate { (k, v) -> k.lowercase() to v }
        val contentDisposition = headersLower["content-disposition"]
        val mimeType = headersLower["content-type"]
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "application/octet-stream"
        val fileName = sanitizeFileName(
            URLUtil.guessFileName(response.uri, contentDisposition, mimeType)
        )

        _events.tryEmit(DownloadEvent.Started(fileName))
        logStore.appendHostLog("Starting download: $fileName")

        scope.launch {
            try {
                val savedLocation = if (response.body != null) {
                    response.body!!.use { input ->
                        saveStreamToDownloads(input, fileName, mimeType)
                    }
                } else {
                    downloadViaHttp(response.uri, fileName, mimeType)
                }
                _events.tryEmit(DownloadEvent.Completed(fileName, savedLocation))
                logStore.appendHostLog("Download completed: $fileName -> $savedLocation")
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                _events.tryEmit(DownloadEvent.Failed(fileName, msg))
                logStore.appendHostLog("Download failed ($fileName): $msg")
            }
        }
    }

    private fun downloadViaHttp(uri: String, fileName: String, mimeType: String): String {
        val requestBuilder = Request.Builder().url(uri).get()
        if (isLoopbackPiWebUri(uri)) {
            requestBuilder.header("Authorization", authSecretManager.basicAuthHeaderValue())
        }
        client.newCall(requestBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${resp.message}")
            }
            return resp.body.byteStream().use { input ->
                saveStreamToDownloads(input, fileName, mimeType)
            }
        }
    }

    private fun saveStreamToDownloads(
        input: InputStream,
        fileName: String,
        mimeType: String,
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val itemUri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Failed to create MediaStore download entry")

            try {
                resolver.openOutputStream(itemUri)?.use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                } ?: throw IOException("Unable to open MediaStore output stream")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                return "Downloads/$fileName"
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.isDirectory) downloadsDir.mkdirs()
            val target = uniqueFile(downloadsDir, fileName)
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
            return target.absolutePath
        }
    }

    private fun isLoopbackPiWebUri(uri: String): Boolean {
        return uri.startsWith("http://${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT}/") ||
            uri.startsWith("http://localhost:${BuildConfig.PI_WEB_PORT}/")
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifEmpty { "pi-web-download-${System.currentTimeMillis()}" }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($index)$ext")
            index++
        }
        return candidate
    }
}
