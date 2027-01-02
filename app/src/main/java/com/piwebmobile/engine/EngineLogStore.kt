// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Thread-safe bounded ring buffer for engine PTY output and host diagnostic logs.
 *
 * Automatically redacts `PI_WEB_PASSWORD` via [AuthSecretManager.redact] before storing lines
 * or broadcasting raw ANSI byte chunks to the read-only `Engine Logs` terminal tab.
 */
package com.piwebmobile.engine

import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe bounded log store for Pi-Web engine stdout/stderr PTY output.
 * Redacts PI_WEB_PASSWORD before storing or emitting to UI / terminal listeners.
 */
class EngineLogStore(
    private val authSecretManager: AuthSecretManager,
    private val maxLines: Int = 500,
    private val maxRawBytes: Int = 128 * 1024,
) {
    private val lock = Any()

    @Volatile
    private var originNanos: Long = System.nanoTime()
    private val lines = ArrayDeque<String>(maxLines)
    private val rawChunks = ArrayDeque<ByteArray>()
    private var rawByteCount = 0

    private val _recentLines = MutableStateFlow<List<String>>(emptyList())
    val recentLines: StateFlow<List<String>> = _recentLines.asStateFlow()

    private val _rawStream = MutableSharedFlow<ByteArray>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val rawStream: SharedFlow<ByteArray> = _rawStream.asSharedFlow()

    /**
     * Resets the relative elapsed timer (`+...`) to now.
     * When [onlyIfOlderThanMs] > 0, skips resetting if the timer was already reset recently
     * (so `GeckoRuntime` init and `EngineService` startup share the same cold-start zero point).
     */
    fun resetTimer(onlyIfOlderThanMs: Long = 0L) {
        val now = System.nanoTime()
        synchronized(lock) {
            if (onlyIfOlderThanMs > 0L) {
                val ageMs = (now - originNanos) / 1_000_000L
                if (ageMs in 0L until onlyIfOlderThanMs) return
            }
            originNanos = now
        }
    }

    fun appendHostLog(message: String) {
        val elapsedMs = ((System.nanoTime() - originNanos) / 1_000_000L).coerceAtLeast(0L)
        val wallClock = formatWallClockNow()
        val line = "[host $wallClock +${formatDuration(elapsedMs)}] ${authSecretManager.redact(message)}"
        val bytes = "$line\r\n".toByteArray(StandardCharsets.UTF_8)
        appendRaw(bytes)
    }

    fun appendRaw(chunk: ByteArray) {
        if (chunk.isEmpty()) return
        val decoded = String(chunk, StandardCharsets.UTF_8)
        val sanitized = authSecretManager.redact(decoded)
        val safeBytes = if (sanitized === decoded) chunk.copyOf() else sanitized.toByteArray(StandardCharsets.UTF_8)

        synchronized(lock) {
            rawChunks.addLast(safeBytes)
            rawByteCount += safeBytes.size
            while (rawByteCount > maxRawBytes && rawChunks.isNotEmpty()) {
                rawByteCount -= rawChunks.removeFirst().size
            }

            sanitized
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .split('\n')
                .filter { it.isNotBlank() }
                .forEach { line ->
                    if (lines.size >= maxLines) {
                        lines.removeFirst()
                    }
                    lines.addLast(line)
                }
            _recentLines.value = lines.toList()
        }
        _rawStream.tryEmit(safeBytes)
    }

    fun snapshotRawBytes(): ByteArray = synchronized(lock) {
        val out = ByteArray(rawByteCount)
        var offset = 0
        for (chunk in rawChunks) {
            System.arraycopy(chunk, 0, out, offset, chunk.size)
            offset += chunk.size
        }
        out
    }

    fun clear() {
        synchronized(lock) {
            lines.clear()
            rawChunks.clear()
            rawByteCount = 0
            originNanos = System.nanoTime()
            _recentLines.value = emptyList()
        }
    }

    companion object {
        private val clockFormatter = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        }

        private fun formatWallClockNow(): String =
            runCatching { clockFormatter.get()?.format(Date()).orEmpty() }.getOrDefault("")

        fun formatDuration(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            return when {
                safe < 1_000L -> "${safe}ms"
                safe < 60_000L -> String.format(Locale.US, "%.2fs", safe / 1000.0)
                else -> {
                    val totalSec = safe / 1000L
                    val mins = totalSec / 60L
                    val secs = totalSec % 60L
                    String.format(Locale.US, "%dm%02ds", mins, secs)
                }
            }
        }
    }
}
