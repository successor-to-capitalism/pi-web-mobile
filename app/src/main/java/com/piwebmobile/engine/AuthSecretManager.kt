// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Generates and stores the 256-bit (64-hex-char) `PI_WEB_PASSWORD` secret in private `filesDir/.auth`
 * with strict `0700`/`0600` POSIX permissions.
 *
 * Security invariants:
 * - Never written to `/sdcard`, SAF exports, or logs.
 * - Used by [EngineService] for Basic Auth health probes (`pi:<secret>`), by [GeckoRuntimeHolder]
 *   for silent login, and by [EngineLogStore] to redact any accidental secret occurrence.
 */
package com.piwebmobile.engine

import android.content.Context
import android.system.Os
import android.util.Base64
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

/**
 * Manages the high-entropy PI_WEB_PASSWORD used to protect 127.0.0.1:30141
 * against unauthorized access from other apps on the same device.
 *
 * Security invariants:
 * - Stored strictly inside app private filesDir with 0700 dir / 0600 file permissions.
 * - Never written to /sdcard, shared storage, or logs.
 * - Always injected into pi-web via process environment (never CLI args).
 */
class AuthSecretManager(context: Context) {
    private val secretDir: File = File(context.applicationContext.filesDir, ".auth")
    private val secretFile: File = File(secretDir, "pi-web-secret")
    private val secureRandom = SecureRandom()
    private val lock = Any()

    @Volatile
    private var cachedSecret: String? = null

    fun getOrCreateSecret(): String {
        cachedSecret?.let { return it }
        synchronized(lock) {
            cachedSecret?.let { return it }
            val loaded = readSecretIfValid()
            if (loaded != null) {
                cachedSecret = loaded
                return loaded
            }
            val generated = generateHexSecret()
            writeSecretAtomically(generated)
            cachedSecret = generated
            return generated
        }
    }

    fun rotateSecret(): String = synchronized(lock) {
        val generated = generateHexSecret()
        writeSecretAtomically(generated)
        cachedSecret = generated
        generated
    }

    fun basicAuthHeaderValue(secret: String = getOrCreateSecret()): String {
        val raw = "$PI_WEB_AUTH_USERNAME:$secret".toByteArray(StandardCharsets.UTF_8)
        val encoded = Base64.encodeToString(raw, Base64.NO_WRAP)
        return "Basic $encoded"
    }

    fun redact(text: String): String {
        val secret = cachedSecret ?: return text
        if (secret.isEmpty() || !text.contains(secret)) return text
        return text.replace(secret, "[REDACTED]")
    }

    private fun readSecretIfValid(): String? {
        if (!secretFile.isFile) return null
        val content = runCatching { secretFile.readText(StandardCharsets.UTF_8).trim() }.getOrNull()
            ?: return null
        if (!SECRET_REGEX.matches(content)) return null
        enforcePermissions(secretDir, 0x1C0) // 0700
        enforcePermissions(secretFile, 0x180) // 0600
        return content
    }

    private fun writeSecretAtomically(secret: String) {
        if (!secretDir.isDirectory && !secretDir.mkdirs()) {
            throw IllegalStateException("Unable to create private auth directory")
        }
        enforcePermissions(secretDir, 0x1C0) // 0700

        val tmpFile = File(secretDir, "pi-web-secret.tmp")
        tmpFile.writeText(secret, StandardCharsets.UTF_8)
        enforcePermissions(tmpFile, 0x180) // 0600

        if (!tmpFile.renameTo(secretFile)) {
            secretFile.writeText(secret, StandardCharsets.UTF_8)
            tmpFile.delete()
        }
        enforcePermissions(secretFile, 0x180) // 0600
    }

    private fun enforcePermissions(target: File, mode: Int) {
        runCatching { Os.chmod(target.absolutePath, mode) }
    }

    private fun generateHexSecret(): String {
        val bytes = ByteArray(SECRET_BYTE_LENGTH)
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(SECRET_BYTE_LENGTH * 2)
        for (b in bytes) {
            sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
            sb.append(HEX_CHARS[b.toInt() and 0x0F])
        }
        return sb.toString()
    }

    companion object {
        const val PI_WEB_AUTH_USERNAME = "pi"
        private const val SECRET_BYTE_LENGTH = 32 // 64 hex chars (256-bit entropy)
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
        private val SECRET_REGEX = Regex("^[0-9a-f]{64}$")
    }
}
