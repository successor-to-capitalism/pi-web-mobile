// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Process-wide [GeckoRuntime] singleton and silent authentication bridge.
 *
 * Installs the built-in `pi-auth` WebExtension, obtains the signed session cookie
 * (`pi_web_session_http` on newer pi-web or `pi_web_session` on <=0.26.x) via native
 * same-origin `POST /api/web-auth`, injects it over [WebExtension.Port], and relays
 * 401 re-auth & `pi-web:session-row-contextmenu` events.
 */
package com.piwebmobile.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.piwebmobile.BuildConfig
import com.piwebmobile.engine.AuthSecretManager
import com.piwebmobile.engine.EngineLogStore
import java.io.IOException
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension

sealed interface WebAuthState {
    data object Idle : WebAuthState
    data object Authenticating : WebAuthState
    data object Authenticated : WebAuthState
    data class Failed(val message: String) : WebAuthState
}

data class SessionRowContextMenuEvent(
    val id: String,
    val path: String,
    val cwd: String,
    val name: String,
)

private data class SignedSessionCookie(
    val name: String,
    val value: String,
)

/**
 * Holds the single process-wide GeckoRuntime and manages silent authentication
 * via the built-in `pi-auth` WebExtension.
 *
 * Authentication flow:
 * 1. Native OkHttp performs same-origin `POST http://127.0.0.1:30141/api/web-auth`
 *    with `{"password": "<PI_WEB_PASSWORD>"}` and extracts the signed
 *    `pi_web_session_http` HttpOnly cookie value.
 * 2. Native host sends ONLY the signed cookie value (never the raw password) over
 *    `WebExtension.Port` to `pi-auth`, which writes it into GeckoRuntime's
 *    HttpOnly cookie jar via `browser.cookies.set(...)`.
 * 3. All GeckoSessions in the default context share this cookie jar and SharedWorker.
 */
class GeckoRuntimeHolder(
    context: Context,
    private val authSecretManager: AuthSecretManager,
    private val logStore: EngineLogStore,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val authMutex = Mutex()

    private val loopbackClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var runtimeInstance: GeckoRuntime? = null

    @Volatile
    private var extensionPort: WebExtension.Port? = null

    @Volatile
    private var vmExtensionPort: WebExtension.Port? = null

    @Volatile
    private var pendingUserScript: String? = null

    private val _installedExtension = MutableStateFlow<WebExtension?>(null)
    val installedExtension: StateFlow<WebExtension?> = _installedExtension.asStateFlow()

    @Volatile
    private var portReadyDeferred: CompletableDeferred<WebExtension.Port> = CompletableDeferred()

    @Volatile
    private var vmPortReadyDeferred: CompletableDeferred<WebExtension.Port> = CompletableDeferred()

    private val pendingCookieResults = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()
    private val pendingVmSyncResults = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()

    private val _authState = MutableStateFlow<WebAuthState>(WebAuthState.Idle)
    val authState: StateFlow<WebAuthState> = _authState.asStateFlow()

    private val _authRefreshedEvents = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val authRefreshedEvents: SharedFlow<Unit> = _authRefreshedEvents.asSharedFlow()

    private val _sessionRowMenuEvents = MutableSharedFlow<SessionRowContextMenuEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val sessionRowMenuEvents: SharedFlow<SessionRowContextMenuEvent> = _sessionRowMenuEvents.asSharedFlow()

    /**
     * Returns (creating on Main thread if needed) the single global GeckoRuntime.
     */
    fun getOrCreateRuntime(): GeckoRuntime {
        runtimeInstance?.let { return it }
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "GeckoRuntime must be initialized on the Main thread"
        }
        synchronized(this) {
            runtimeInstance?.let { return it }
            val settings = GeckoRuntimeSettings.Builder()
                .javaScriptEnabled(true)
                .webFontsEnabled(true)
                .allowInsecureConnections(GeckoRuntimeSettings.ALLOW_ALL)
                .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
                .consoleOutput(BuildConfig.DEBUG)
                .remoteDebuggingEnabled(BuildConfig.DEBUG)
                .build()

            val runtimeStartNs = System.nanoTime()
            val runtime = GeckoRuntime.create(appContext, settings)
            val runtimeMs = (System.nanoTime() - runtimeStartNs) / 1_000_000L
            runtimeInstance = runtime
            logStore.appendHostLog("GeckoRuntime created in ${EngineLogStore.formatDuration(runtimeMs)}.")
            installAuthExtension(runtime)
            installViolentmonkeyExtension(runtime)
            return runtime
        }
    }

    /**
     * Ensures the GeckoRuntime cookie jar has a valid signed Pi-Web session HttpOnly cookie
     * (`pi_web_session` or `pi_web_session_http`) for `http://127.0.0.1:30141`.
     * Safe to call repeatedly; serialized via [authMutex].
     */
    suspend fun ensureAuthenticated(forceRefresh: Boolean = false): Result<Unit> = authMutex.withLock {
        if (!forceRefresh && _authState.value is WebAuthState.Authenticated) {
            return Result.success(Unit)
        }
        _authState.value = WebAuthState.Authenticating
        return try {
            val authStartNs = System.nanoTime()
            val runtime = withContext(Dispatchers.Main) { getOrCreateRuntime() }
            if (extensionPort == null && portReadyDeferred.isCompleted) {
                withContext(Dispatchers.Main) {
                    portReadyDeferred = CompletableDeferred()
                    installAuthExtension(runtime)
                }
            }
            val httpStartNs = System.nanoTime()
            val signedCookie = withContext(Dispatchers.IO) { fetchSignedSessionCookie() }
            val httpMs = (System.nanoTime() - httpStartNs) / 1_000_000L
            val injectStartNs = System.nanoTime()
            injectCookieIntoGecko(signedCookie)
            val injectMs = (System.nanoTime() - injectStartNs) / 1_000_000L
            // Ensure Violentmonkey's single script is committed to its DB before the first page opens
            pendingUserScript?.let { code ->
                awaitUserScriptSync(code, timeoutMs = 3_000L)
            }
            val totalMs = (System.nanoTime() - authStartNs) / 1_000_000L
            _authState.value = WebAuthState.Authenticated
            logStore.appendHostLog(
                "GeckoView silent authentication succeeded (cookie=${signedCookie.name}, " +
                    "http=${EngineLogStore.formatDuration(httpMs)}, " +
                    "inject=${EngineLogStore.formatDuration(injectMs)}, " +
                    "total=${EngineLogStore.formatDuration(totalMs)})."
            )
            if (forceRefresh) {
                _authRefreshedEvents.tryEmit(Unit)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            _authState.value = WebAuthState.Failed(msg)
            logStore.appendHostLog("GeckoView silent authentication failed: $msg")
            Result.failure(e)
        }
    }

    fun resetAuthState() {
        _authState.value = WebAuthState.Idle
    }

    /**
     * Pushes the active single-userscript source to the built-in official Violentmonkey
     * extension (`piViolentmonkey` native port) so Violentmonkey's real runtime parses,
     * stores, and injects it into every web page.
     */
    fun syncUserScript(code: String) {
        pendingUserScript = code
        val port = vmExtensionPort ?: return
        val payload = JSONObject()
            .put("type", "setUserScript")
            .put("code", code)
        mainHandler.post {
            runCatching { port.postMessage(payload) }
        }
    }

    /**
     * Best-effort await for Violentmonkey to finish committing [code] into its database
     * so cold-start page loads immediately receive the script at `document-start`.
     */
    private suspend fun awaitUserScriptSync(code: String, timeoutMs: Long) {
        runCatching {
            val port = vmExtensionPort ?: withTimeout(timeoutMs) {
                vmPortReadyDeferred.await()
            }
            val requestId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<Result<Unit>>()
            pendingVmSyncResults[requestId] = deferred
            val payload = JSONObject()
                .put("type", "setUserScript")
                .put("requestId", requestId)
                .put("code", code)
            mainHandler.post {
                try {
                    port.postMessage(payload)
                } catch (t: Throwable) {
                    pendingVmSyncResults.remove(requestId)?.complete(Result.failure(t))
                }
            }
            try {
                withTimeout(timeoutMs) { deferred.await() }
            } finally {
                pendingVmSyncResults.remove(requestId)
            }
        }
    }

    private fun installViolentmonkeyExtension(runtime: GeckoRuntime) {
        val vmMessageDelegate = object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                logStore.appendHostLog("Built-in extension violentmonkey connected native port.")
                port.setDelegate(
                    object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            handleViolentmonkeyMessage(message)
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (vmExtensionPort === port) {
                                vmExtensionPort = null
                                vmPortReadyDeferred = CompletableDeferred()
                            }
                            logStore.appendHostLog("Built-in extension violentmonkey native port disconnected.")
                        }
                    },
                )
                vmExtensionPort = port
                pendingUserScript?.let { code ->
                    runCatching {
                        port.postMessage(
                            JSONObject()
                                .put("type", "setUserScript")
                                .put("code", code),
                        )
                    }
                }
                if (!vmPortReadyDeferred.isCompleted) {
                    vmPortReadyDeferred.complete(port)
                }
            }
        }

        runtime.webExtensionController
            .installBuiltIn(VIOLENTMONKEY_URI)
            .accept(
                { ext ->
                    if (ext != null) {
                        ext.setMessageDelegate(vmMessageDelegate, VIOLENTMONKEY_NATIVE_APP_ID)
                        logStore.appendHostLog("Built-in extension violentmonkey installed (v${ext.metaData.version}).")
                    }
                },
                { err ->
                    val msg = err?.message ?: err?.toString() ?: "unknown error"
                    logStore.appendHostLog("Failed to install violentmonkey extension: $msg")
                    if (!vmPortReadyDeferred.isCompleted) {
                        vmPortReadyDeferred.completeExceptionally(IOException("violentmonkey install failed: $msg"))
                    }
                },
            )
    }

    private fun handleViolentmonkeyMessage(message: Any) {
        val json = message as? JSONObject ?: return
        when (json.optString("type")) {
            "ready" -> {
                val hasHandler = json.optBoolean("hasHandler", true)
                val bgErrors = json.optJSONArray("errors")
                if (!hasHandler) {
                    logStore.appendHostLog("Violentmonkey warning: handleCommandMessage is unavailable.")
                }
                if (bgErrors != null && bgErrors.length() > 0) {
                    for (i in 0 until bgErrors.length()) {
                        logStore.appendHostLog("Violentmonkey bg error: ${bgErrors.optString(i)}")
                    }
                }
                vmExtensionPort?.let { port ->
                    if (!vmPortReadyDeferred.isCompleted) {
                        vmPortReadyDeferred.complete(port)
                    }
                }
            }

            "syncResult" -> {
                val requestId = json.optString("requestId")
                val ok = json.optBoolean("ok", false)
                val skipped = json.optBoolean("skipped", false)
                val error = json.optString("error", "")
                val errors = json.optString("errors", "")
                if (!ok) {
                    logStore.appendHostLog(
                        "Violentmonkey script sync error: ${error.ifBlank { "unknown" }}",
                    )
                } else if (!skipped) {
                    val count = json.optInt("count", -1)
                    val id = json.optInt("id", -1)
                    val suffix = if (errors.isNotBlank() && errors != "null") ", errors=$errors" else ""
                    logStore.appendHostLog(
                        "Violentmonkey script synced (count=$count, id=$id$suffix).",
                    )
                }
                if (requestId.isNotBlank()) {
                    val deferred = pendingVmSyncResults.remove(requestId)
                    if (ok) {
                        deferred?.complete(Result.success(Unit))
                    } else {
                        deferred?.complete(Result.failure(IOException(error.ifBlank { "Violentmonkey sync failed" })))
                    }
                }
            }
        }
    }

    private fun installAuthExtension(runtime: GeckoRuntime) {
        val messageDelegate = object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                logStore.appendHostLog("Built-in extension pi-auth connected native port.")
                port.setDelegate(
                    object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            handleExtensionMessage(message)
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (extensionPort === port) {
                                extensionPort = null
                                portReadyDeferred = CompletableDeferred()
                            }
                            logStore.appendHostLog("Built-in extension pi-auth native port disconnected.")
                        }
                    },
                )
                extensionPort = port
                if (!portReadyDeferred.isCompleted) {
                    portReadyDeferred.complete(port)
                }
            }
        }

        runtime.webExtensionController
            .installBuiltIn(EXTENSION_URI)
            .accept(
                { ext ->
                    if (ext != null) {
                        ext.setMessageDelegate(messageDelegate, NATIVE_APP_ID)
                        _installedExtension.value = ext
                        logStore.appendHostLog("Built-in extension pi-auth installed (v${ext.metaData.version}).")
                    }
                },
                { err ->
                    val msg = err?.message ?: err?.toString() ?: "unknown error"
                    logStore.appendHostLog("Failed to install pi-auth extension: $msg")
                    if (!portReadyDeferred.isCompleted) {
                        portReadyDeferred.completeExceptionally(IOException("pi-auth install failed: $msg"))
                    }
                },
            )
    }

    private fun handleExtensionMessage(message: Any) {
        val json = message as? JSONObject ?: return
        when (json.optString("type")) {
            "ready" -> {
                extensionPort?.let { port ->
                    if (!portReadyDeferred.isCompleted) {
                        portReadyDeferred.complete(port)
                    }
                }
            }

            "setCookieResult" -> {
                val requestId = json.optString("requestId")
                val ok = json.optBoolean("ok", false)
                val error = json.optString("error", "Unknown cookie error")
                val deferred = pendingCookieResults.remove(requestId)
                if (ok) {
                    deferred?.complete(Result.success(Unit))
                } else {
                    deferred?.complete(Result.failure(IOException(error)))
                }
            }

            "authRequired" -> {
                logStore.appendHostLog("pi-auth detected HTTP 401 on loopback; refreshing session cookie...")
                scope.launch {
                    ensureAuthenticated(forceRefresh = true)
                }
            }

            "sessionRowContextMenu" -> {
                val id = json.optString("id")
                if (id.isNotBlank()) {
                    _sessionRowMenuEvents.tryEmit(
                        SessionRowContextMenuEvent(
                            id = id,
                            path = json.optString("path"),
                            cwd = json.optString("cwd"),
                            name = json.optString("name"),
                        ),
                    )
                }
            }
        }
    }

    private fun fetchSignedSessionCookie(): SignedSessionCookie {
        val secret = authSecretManager.getOrCreateSecret()
        val payload = JSONObject().put("password", secret).toString()
        val request = Request.Builder()
            .url(WEB_AUTH_URL)
            .header("Origin", PI_WEB_ORIGIN)
            .header("Sec-Fetch-Site", "same-origin")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        loopbackClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("POST /api/web-auth failed with HTTP ${response.code}")
            }
            val setCookies = response.headers("Set-Cookie")
            for (candidateName in ACCEPTED_SESSION_COOKIE_NAMES) {
                val matched = setCookies.firstOrNull { it.startsWith("$candidateName=") }
                    ?: continue
                val token = matched
                    .substringAfter("$candidateName=")
                    .substringBefore(';')
                    .trim()
                if (token.isNotEmpty()) {
                    return SignedSessionCookie(name = candidateName, value = token)
                }
            }
            val observedNames = setCookies
                .map { it.substringBefore('=').trim() }
                .filter { it.isNotEmpty() }
            throw IOException(
                "Response missing expected session Set-Cookie header " +
                    "(expected one of ${ACCEPTED_SESSION_COOKIE_NAMES.joinToString(", ")}, " +
                    "observed=${observedNames.ifEmpty { listOf("none") }.joinToString(", ")})"
            )
        }
    }

    private suspend fun injectCookieIntoGecko(cookie: SignedSessionCookie) {
        val port = extensionPort ?: withTimeout(10_000L) {
            portReadyDeferred.await()
        }
        val requestId = UUID.randomUUID().toString()
        val resultDeferred = CompletableDeferred<Result<Unit>>()
        pendingCookieResults[requestId] = resultDeferred

        val message = JSONObject()
            .put("type", "setCookie")
            .put("requestId", requestId)
            .put("name", cookie.name)
            .put("value", cookie.value)
            .put("password", authSecretManager.getOrCreateSecret())
            .put("maxAgeSeconds", SESSION_COOKIE_MAX_AGE_SECONDS)

        mainHandler.post {
            try {
                port.postMessage(message)
            } catch (t: Throwable) {
                pendingCookieResults.remove(requestId)?.complete(Result.failure(t))
            }
        }

        val outcome = try {
            withTimeout(10_000L) { resultDeferred.await() }
        } finally {
            pendingCookieResults.remove(requestId)
        }
        outcome.getOrThrow()
    }

    companion object {
        const val PI_WEB_ORIGIN = "http://${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT}"
        const val DEFAULT_PI_WEB_URL = "$PI_WEB_ORIGIN/"
        private const val WEB_AUTH_URL = "$PI_WEB_ORIGIN/api/web-auth"
        // @agegr/pi-web <=0.26.x issues `pi_web_session` for both HTTP & HTTPS;
        // newer upstream splits plain-HTTP into `pi_web_session_http`. Support both.
        private val ACCEPTED_SESSION_COOKIE_NAMES = listOf(
            "pi_web_session_http",
            "pi_web_session",
        )
        private const val SESSION_COOKIE_MAX_AGE_SECONDS = 60 * 60 * 24 * 30
        private const val EXTENSION_URI = "resource://android/assets/extensions/pi-auth/"
        private const val EXTENSION_ID = "pi-auth@piwebmobile.local"
        private const val NATIVE_APP_ID = "piAuth"
        private const val VIOLENTMONKEY_URI = "resource://android/assets/extensions/violentmonkey/"
        private const val VIOLENTMONKEY_NATIVE_APP_ID = "piViolentmonkey"
        const val TAB_BRIDGE_APP_ID = "piTabBridge"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
