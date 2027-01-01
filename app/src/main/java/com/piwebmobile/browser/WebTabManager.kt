/**
 * Multi-tab [GeckoSession] pool bound to the single shared [GeckoRuntime].
 *
 * All sessions share the default non-isolated context (`contextId = null`, `usePrivateMode = false`)
 * so `SharedWorker` event streams and session cookies are shared across tabs.
 * Tracks each tab's live user last-sentence snippet (first 10 chars, strictly user messages via
 * `nativeMessagingFromContent`) separately from optional user-defined `customName` (max 10 chars),
 * and persists both across app restarts.
 */
package com.piwebmobile.browser

import android.content.ComponentCallbacks2
import android.os.Handler
import android.os.Looper
import com.piwebmobile.BuildConfig
import com.piwebmobile.data.DEFAULT_WEB_ZOOM_PERCENT
import com.piwebmobile.data.MAX_WEB_ZOOM_PERCENT
import com.piwebmobile.data.MIN_WEB_ZOOM_PERCENT
import com.piwebmobile.data.PreferencesStore
import com.piwebmobile.engine.EngineLogStore
import com.piwebmobile.i18n.AppI18n
import com.piwebmobile.i18n.AppLocale
import com.piwebmobile.ui.theme.AppThemeHolder
import com.piwebmobile.ui.theme.AppThemePreference
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebResponse

const val MAX_TAB_LABEL_CHARS = 10

/**
 * Truncates text cleanly by Unicode code points (preventing split emoji/CJK surrogate pairs)
 * to at most [maxCodePoints] characters after collapsing whitespace.
 */
fun trimTabLabel(raw: String, maxCodePoints: Int = MAX_TAB_LABEL_CHARS): String {
    val normalized = raw.replace(Regex("\\s+"), " ").trim()
    if (normalized.isEmpty()) return ""
    var codePoints = 0
    var index = 0
    while (index < normalized.length && codePoints < maxCodePoints) {
        index += Character.charCount(normalized.codePointAt(index))
        codePoints++
    }
    return normalized.substring(0, index).trim()
}

@Serializable
data class TabViewState(
    val url: String = "",
    val scrollTop: Int = 0,
    val scrollRatio: Float = 0f,
    val anchorKey: String = "",
    val anchorOffsetRatio: Float = 0f,
    val expandedKeys: List<String> = emptyList(),
    val updatedAtMs: Long = 0L,
)

@Serializable
data class PersistedTabRecord(
    val id: String,
    val url: String,
    val title: String = "Pi-Web",
    val customName: String? = null,
    val lastUserSentence: String = "",
    val viewState: TabViewState? = null, // 新增：保存会话的滚动与展开态
)

data class WebTabUiState(
    val id: String,
    val url: String,
    val title: String,
    val customName: String? = null,
    val lastUserSentence: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isHibernated: Boolean = false,
    val isCrashed: Boolean = false,
) {
    /**
     * Single-line menu display label:
     * 1. User's explicit rename (`customName`, <= 10 chars) always wins until cleared.
     * 2. Otherwise live first 10 chars of the user's latest message in this session.
     * 3. Fallback for brand-new empty sessions.
     */
    val displayLabel: String
        get() = customName?.takeIf { it.isNotBlank() }
            ?: lastUserSentence.takeIf { it.isNotBlank() }
            ?: AppI18n.strings().newSession
}

data class TabPoolSnapshot(
    val tabs: List<WebTabUiState> = emptyList(),
    val activeTabId: String? = null,
) {
    val activeTab: WebTabUiState?
        get() = tabs.firstOrNull { it.id == activeTabId }
}

private class ManagedTab(
    val id: String,
    var url: String,
    var title: String,
    var customName: String? = null,
    var lastUserSentence: String = "",
    var session: GeckoSession?,
    var progress: Int = 0,
    var isLoading: Boolean = false,
    var canGoBack: Boolean = false,
    var canGoForward: Boolean = false,
    var isHibernated: Boolean = false,
    var isCrashed: Boolean = false,
    var lastAccessedAtMs: Long = System.currentTimeMillis(),
    var bridgePort: WebExtension.Port? = null,
    var pendingRestoreState: TabViewState? = null,
    var currentViewState: TabViewState? = null, // 运行时状态
) {
    fun toUiState(): WebTabUiState = WebTabUiState(
        id = id,
        url = url,
        title = title.ifBlank { "Pi-Web" },
        customName = customName,
        lastUserSentence = lastUserSentence,
        progress = progress,
        isLoading = isLoading,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
        isHibernated = isHibernated,
        isCrashed = isCrashed,
    )

    fun toPersistedRecord(): PersistedTabRecord = PersistedTabRecord(
        id = id,
        url = url,
        title = title,
        customName = customName,
        lastUserSentence = lastUserSentence,
        viewState = currentViewState,
    )
}

/**
 * Manages the pool of GeckoSessions bound to the single global GeckoRuntime.
 *
 * Key design choices from the v2.0 blueprint:
 * - Every GeckoSession uses the same default non-isolated context (contextId = null,
 *   usePrivateMode = false) so all tabs share the session cookie and Pi-Web's SharedWorker hub.
 * - Full-performance policy: switching tabs never destroys inactive sessions;
 *   only `TRIM_MEMORY_RUNNING_CRITICAL` hibernates LRU inactive tabs and restores
 *   their URL on revisit.
 * - Each GeckoSession binds a per-session `piTabBridge` WebExtension MessageDelegate so
 *   `content.js` reports the user's latest sentence snippet directly to the owning tab.
 */
class WebTabManager(
    private val runtimeHolder: GeckoRuntimeHolder,
    private val preferencesStore: PreferencesStore,
    private val downloadManager: WebDownloadManager,
    val promptController: WebPromptController,
    private val logStore: EngineLogStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val json = Json { ignoreUnknownKeys = true }

    private val tabs = mutableListOf<ManagedTab>()
    private var activeTabId: String? = null
    private var restored = false
    private var loadedAfterAuth = false
    private var desktopModeEnabled = false
    private var webZoomPercent: Int = DEFAULT_WEB_ZOOM_PERCENT
    private var webLocaleTag: String = AppI18n.currentLocale().tag
    private var webThemeId: String = AppThemeHolder.currentPreference().id
    private var hasExplicitWebTheme: Boolean = AppThemeHolder.hasExplicitPreference()
    private var webUserScript: String? = null
    private var pendingPersistRunnable: Runnable? = null

    @Volatile
    private var preloadedTabsState: Pair<List<PersistedTabRecord>, String?>? = null

    @Volatile
    private var preloadStarted = false

    private val _snapshot = MutableStateFlow(TabPoolSnapshot())
    val snapshot: StateFlow<TabPoolSnapshot> = _snapshot.asStateFlow()

    private val _activeSession = MutableStateFlow<GeckoSession?>(null)
    val activeSession: StateFlow<GeckoSession?> = _activeSession.asStateFlow()

    init {
        scope.launch {
            runtimeHolder.authRefreshedEvents.collect {
                mainHandler.post { reloadOpenTabs() }
            }
        }
        scope.launch {
            runtimeHolder.installedExtension.collect { ext ->
                if (ext != null) {
                    mainHandler.post {
                        tabs.forEach { tab ->
                            tab.session?.let { attachTabBridgeDelegate(tab, it, ext) }
                        }
                    }
                }
            }
        }
    }

    /**
     * Preloads persisted tab records from DataStore asynchronously during cold boot so
     * [initializeAndLoadAfterAuth] can immediately open the active tab without waiting on disk I/O.
     */
    fun preloadPersistedTabs() {
        if (restored || preloadStarted) return
        preloadStarted = true
        scope.launch {
            val (savedJson, savedActiveId) = preferencesStore.loadSavedTabsState()
            val records = savedJson?.let { raw ->
                runCatching { json.decodeFromString<List<PersistedTabRecord>>(raw) }.getOrNull()
            }.orEmpty().filter { it.url.isNotBlank() }
            preloadedTabsState = records to savedActiveId
        }
    }

    /**
     * Restores persisted tabs (or creates a default Pi-Web tab) and opens them once
     * the local server is authenticated. Must be called on the Main thread.
     */
    fun initializeAndLoadAfterAuth() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (restored && loadedAfterAuth) {
            if (tabs.isEmpty()) {
                createTab(GeckoRuntimeHolder.DEFAULT_PI_WEB_URL, select = true)
            }
            return
        }

        if (!restored) {
            val preloaded = preloadedTabsState
            if (preloaded != null) {
                applyRestoredRecordsOnMain(preloaded.first, preloaded.second)
            } else {
                scope.launch {
                    val (savedJson, savedActiveId) = preferencesStore.loadSavedTabsState()
                    val restoredRecords = savedJson?.let { raw ->
                        runCatching { json.decodeFromString<List<PersistedTabRecord>>(raw) }.getOrNull()
                    }.orEmpty().filter { it.url.isNotBlank() }

                    mainHandler.post {
                        applyRestoredRecordsOnMain(restoredRecords, savedActiveId)
                    }
                }
            }
        } else if (!loadedAfterAuth) {
            loadedAfterAuth = true
            val active = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
            if (active != null) {
                active.isHibernated = false
                ensureSessionOpen(active, loadUrl = true)
            }
            updateActiveSessionFlow()
            emitSnapshotAndPersist()
        }
    }

    private fun applyRestoredRecordsOnMain(
        restoredRecords: List<PersistedTabRecord>,
        savedActiveId: String?,
    ) {
        if (restored) return
        restored = true
        if (restoredRecords.isEmpty()) {
            createTabInternal(
                id = UUID.randomUUID().toString(),
                url = GeckoRuntimeHolder.DEFAULT_PI_WEB_URL,
                title = "Pi-Web",
                customName = null,
                lastUserSentence = "",
                select = true,
                loadImmediately = true,
            )
        } else {
            val targetId = savedActiveId?.takeIf { id -> restoredRecords.any { it.id == id } }
                ?: restoredRecords.first().id

            // Active-tab-first restoration: open and load ONLY the active tab immediately so
            // background tabs do not contend with the single PRoot Node.js server during cold start.
            // Background tabs remain lazy-hibernated with their saved viewState intact and wake
            // up seamlessly the moment the user selects them.
            restoredRecords.forEach { rec ->
                val isTarget = rec.id == targetId
                createTabInternal(
                    id = rec.id,
                    url = rec.url,
                    title = rec.title,
                    customName = rec.customName?.let { trimTabLabel(it) }?.ifEmpty { null },
                    lastUserSentence = trimTabLabel(rec.lastUserSentence),
                    select = isTarget,
                    loadImmediately = isTarget,
                    startHibernated = !isTarget,
                ).also {
                    it.currentViewState = rec.viewState
                    it.pendingRestoreState = rec.viewState
                }
            }
        }
        loadedAfterAuth = true
        emitSnapshotAndPersist()
    }

    fun createTab(
        url: String = GeckoRuntimeHolder.DEFAULT_PI_WEB_URL,
        title: String = "Pi-Web",
        select: Boolean = true,
    ): String {
        val id = UUID.randomUUID().toString()
        runOnMain {
            createTabInternal(
                id = id,
                url = url,
                title = title,
                customName = null,
                lastUserSentence = "",
                select = select,
                loadImmediately = true,
            )
            emitSnapshotAndPersist()
        }
        return id
    }

    fun openPiSessionInNewTab(sessionId: String, sessionName: String? = null): String {
        val encoded = URLEncoder.encode(sessionId, StandardCharsets.UTF_8.name())
        val url = "${GeckoRuntimeHolder.DEFAULT_PI_WEB_URL}?session=$encoded"
        val title = sessionName?.takeIf { it.isNotBlank() } ?: "Pi Session"
        return createTab(url = url, title = title, select = true)
    }

    fun selectTab(tabId: String) {
        runOnMain {
            val target = tabs.firstOrNull { it.id == tabId } ?: return@runOnMain
            activeTabId = target.id
            target.lastAccessedAtMs = System.currentTimeMillis()
            if (target.session == null || target.isHibernated || target.isCrashed) {
                target.isHibernated = false
                target.isCrashed = false
                ensureSessionOpen(target, loadUrl = true)
            }
            updateActiveSessionFlow()
            emitSnapshotAndPersist()
        }
    }

    /**
     * Renames a tab. Non-blank text (capped at 10 chars) locks the tab label until the next rename.
     * Blank/empty text clears `customName` so the tab immediately reverts to displaying the
     * live first 10 chars of the user's latest sentence in that session.
     */
    fun renameTab(tabId: String, rawName: String) {
        val cleaned = trimTabLabel(rawName, MAX_TAB_LABEL_CHARS)
        runOnMain {
            val target = tabs.firstOrNull { it.id == tabId } ?: return@runOnMain
            target.customName = cleaned.ifEmpty { null }
            emitSnapshotAndPersist()
        }
    }

    fun closeTab(tabId: String) {
        runOnMain {
            val index = tabs.indexOfFirst { it.id == tabId }
            if (index < 0) return@runOnMain
            val removed = tabs.removeAt(index)
            runCatching { removed.session?.close() }
            removed.session = null

            if (tabs.isEmpty()) {
                createTabInternal(
                    id = UUID.randomUUID().toString(),
                    url = GeckoRuntimeHolder.DEFAULT_PI_WEB_URL,
                    title = "Pi-Web",
                    customName = null,
                    lastUserSentence = "",
                    select = true,
                    loadImmediately = true,
                )
            } else if (activeTabId == tabId) {
                val nextIndex = index.coerceAtMost(tabs.lastIndex)
                val nextTab = tabs[nextIndex]
                activeTabId = nextTab.id
                nextTab.lastAccessedAtMs = System.currentTimeMillis()
                if (nextTab.session == null || nextTab.isHibernated) {
                    nextTab.isHibernated = false
                    ensureSessionOpen(nextTab, loadUrl = true)
                }
            }
            updateActiveSessionFlow()
            emitSnapshotAndPersist()
        }
    }

    fun reloadActiveTab() {
        runOnMain {
            val tab = tabs.firstOrNull { it.id == activeTabId } ?: return@runOnMain
            if (tab.session == null || tab.isHibernated || tab.isCrashed) {
                tab.isHibernated = false
                tab.isCrashed = false
                ensureSessionOpen(tab, loadUrl = true)
                updateActiveSessionFlow()
            } else {
                tab.session?.reload()
            }
            emitSnapshot()
        }
    }

    fun reloadOpenTabs() {
        runOnMain {
            tabs.forEach { tab ->
                val session = tab.session
                if (session != null && session.isOpen && !tab.isHibernated) {
                    session.reload()
                }
            }
        }
    }

    /**
     * Switches all sessions between mobile mode (portrait) and desktop mode (landscape)
     * by updating GeckoView `userAgentMode` & `viewportMode`. Reloads active open tabs
     * only when the mode actually changes.
     */
    fun setDesktopMode(enabled: Boolean) {
        runOnMain {
            if (desktopModeEnabled == enabled) return@runOnMain
            desktopModeEnabled = enabled
            val uaMode = if (enabled) {
                GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            }
            val vpMode = if (enabled) {
                GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            }
            tabs.forEach { tab ->
                val session = tab.session ?: return@forEach
                session.settings.userAgentMode = uaMode
                session.settings.viewportMode = vpMode
                if (session.isOpen && !tab.isHibernated) {
                    session.reload()
                }
            }
        }
    }

    /**
     * Broadcasts the desired CSS web zoom percentage (50..200) to all open tabs
     * over the persistent `piTabBridge` port without reloading pages.
     */
    fun setWebZoomPercent(percent: Int) {
        val clamped = percent.coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT)
        runOnMain {
            if (webZoomPercent == clamped) return@runOnMain
            webZoomPercent = clamped
            val payload = JSONObject()
                .put("type", "setWebZoom")
                .put("zoomPercent", clamped)
            tabs.forEach { tab ->
                runCatching { tab.bridgePort?.postMessage(payload) }
            }
        }
    }

    /**
     * Broadcasts the active Pi-Web UI locale (`en`, `zh-CN`, `zh-TW`, `ko`, `ru`, `ar`, `fr`)
     * to all open tabs over `piTabBridge` so Pi-Web's `localStorage["pi-locale"]` stays aligned
     * with the Android app language.
     */
    fun setWebLocale(locale: AppLocale, reloadIfChanged: Boolean = false) {
        val tag = locale.tag
        runOnMain {
            val changed = webLocaleTag != tag
            webLocaleTag = tag
            val payload = JSONObject()
                .put("type", "setWebLocale")
                .put("locale", tag)
                .put("reload", reloadIfChanged && changed)
            tabs.forEach { tab ->
                runCatching { tab.bridgePort?.postMessage(payload) }
            }
        }
    }

    /**
     * Broadcasts the active Pi-Web theme preference (`auto`, `light`, `dark`, `mist`, etc.)
     * to all open tabs over `piTabBridge` so Pi-Web's `localStorage["pi-theme"]` stays synced
     * with the Android host settings (outer -> inner sync).
     */
    fun setWebTheme(
        themeId: String,
        explicit: Boolean = true,
        reloadIfChanged: Boolean = false,
    ) {
        val normalized = AppThemePreference.normalizeId(themeId)
        runOnMain {
            val changed = webThemeId != normalized
            val prevExplicit = hasExplicitWebTheme
            webThemeId = normalized
            if (explicit) {
                hasExplicitWebTheme = true
            }
            if (!changed && prevExplicit == hasExplicitWebTheme) return@runOnMain
            val payload = JSONObject()
                .put("type", "setWebTheme")
                .put("theme", normalized)
                .put("reload", reloadIfChanged && changed)
                .put("preferWebIfUnset", !hasExplicitWebTheme)
            tabs.forEach { tab ->
                runCatching { tab.bridgePort?.postMessage(payload) }
            }
        }
    }

    /**
     * Broadcasts the active single-userscript content to all open tabs over `piTabBridge`
     * so each tab updates its synchronous `localStorage` cache for zero-FOUC reload injection.
     */
    fun setUserScript(code: String) {
        runOnMain {
            if (webUserScript == code) return@runOnMain
            webUserScript = code
            val payload = JSONObject()
                .put("type", "setUserScript")
                .put("code", code)
            tabs.forEach { tab ->
                runCatching { tab.bridgePort?.postMessage(payload) }
            }
        }
    }

    fun goBackActiveTab(): Boolean {
        val tab = tabs.firstOrNull { it.id == activeTabId } ?: return false
        val session = tab.session ?: return false
        if (!tab.canGoBack) return false
        runOnMain { session.goBack(true) }
        return true
    }

    fun activeTabUrl(): String? = tabs.firstOrNull { it.id == activeTabId }?.url

    /**
     * Memory-pressure policy: only hibernate LRU non-active tabs when Android reports
     * TRIM_MEMORY_RUNNING_CRITICAL (or worse).
     */
    fun onTrimMemory(level: Int) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) return
        runOnMain {
            val inactiveCandidates = tabs
                .filter { it.id != activeTabId && it.session != null && !it.isHibernated }
                .sortedBy { it.lastAccessedAtMs }

            if (inactiveCandidates.isEmpty()) return@runOnMain
            val toHibernateCount = ((inactiveCandidates.size + 1) / 2).coerceAtLeast(1)
            inactiveCandidates.take(toHibernateCount).forEach { tab ->
                logStore.appendHostLog("Memory critical (level=$level): hibernating LRU tab '${tab.toUiState().displayLabel}'")
                tab.pendingRestoreState = tab.currentViewState
                runCatching { tab.session?.close() }
                tab.session = null
                tab.isHibernated = true
                tab.isLoading = false
            }
            emitSnapshot()
        }
    }

    private fun createTabInternal(
        id: String,
        url: String,
        title: String,
        customName: String?,
        lastUserSentence: String,
        select: Boolean,
        loadImmediately: Boolean,
        existingSession: GeckoSession? = null,
        startHibernated: Boolean = false,
    ): ManagedTab {
        val tab = ManagedTab(
            id = id,
            url = url,
            title = title,
            customName = customName,
            lastUserSentence = lastUserSentence,
            session = existingSession,
            isHibernated = startHibernated,
        )
        tabs.add(tab)
        if (select || activeTabId == null) {
            activeTabId = tab.id
            tab.lastAccessedAtMs = System.currentTimeMillis()
        }
        if (existingSession != null) {
            attachDelegates(tab, existingSession)
            if (!existingSession.isOpen) {
                existingSession.open(runtimeHolder.getOrCreateRuntime())
            }
            existingSession.setActive(true)
        } else if (!startHibernated) {
            ensureSessionOpen(tab, loadUrl = loadImmediately)
        }
        if (activeTabId == tab.id) {
            updateActiveSessionFlow()
        }
        return tab
    }

    private fun ensureSessionOpen(tab: ManagedTab, loadUrl: Boolean) {
        val runtime = runtimeHolder.getOrCreateRuntime()
        val session = tab.session ?: createConfiguredSession().also { tab.session = it }
        attachDelegates(tab, session)
        if (!session.isOpen) {
            session.open(runtime)
        }
        // Keep open tabs active so concurrent SharedWorker streams & user-sentence bridge stay live
        session.setActive(true)
        if (loadUrl && tab.url.isNotBlank()) {
            session.loadUri(tab.url)
        }
    }

    private fun createConfiguredSession(): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .contextId(null)
            .allowJavascript(true)
            .suspendMediaWhenInactive(false)
            .userAgentMode(
                if (desktopModeEnabled) {
                    GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                } else {
                    GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                },
            )
            .viewportMode(
                if (desktopModeEnabled) {
                    GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                } else {
                    GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                },
            )
            .build()
        return GeckoSession(settings)
    }

    private fun attachTabBridgeDelegate(
        tab: ManagedTab,
        session: GeckoSession,
        extension: WebExtension,
    ) {
        val delegate = object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                tab.bridgePort = port
                port.setDelegate(
                    object : WebExtension.PortDelegate {
                        override fun onDisconnect(port: WebExtension.Port) {
                            if (tab.bridgePort === port) {
                                tab.bridgePort = null
                            }
                        }
                    },
                )
                runCatching {
                    port.postMessage(
                        JSONObject()
                            .put("type", "setWebZoom")
                            .put("zoomPercent", webZoomPercent),
                    )
                }
                runCatching {
                    port.postMessage(
                        JSONObject()
                            .put("type", "setWebLocale")
                            .put("locale", webLocaleTag)
                            .put("reload", false),
                    )
                }
                runCatching {
                    port.postMessage(
                        JSONObject()
                            .put("type", "setWebTheme")
                            .put("theme", webThemeId)
                            .put("reload", hasExplicitWebTheme)
                            .put("preferWebIfUnset", !hasExplicitWebTheme),
                    )
                }
                webUserScript?.let { code ->
                    runCatching {
                        port.postMessage(
                            JSONObject()
                                .put("type", "setUserScript")
                                .put("code", code),
                        )
                    }
                }
                tab.pendingRestoreState?.let { state ->
                    tab.pendingRestoreState = null
                    runCatching {
                        port.postMessage(
                            JSONObject()
                                .put("type", "restoreTabViewState")
                                .put("state", JSONObject(json.encodeToString(state))),
                        )
                    }
                }
            }

            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender,
            ): GeckoResult<Any>? {
                val payload = message as? JSONObject ?: return null
                if (payload.optString("type") == "userLastSentence") {
                    val snippet = trimTabLabel(payload.optString("text", ""), MAX_TAB_LABEL_CHARS)
                    val reportedUrl = payload.optString("url", "")
                    var changed = false
                    if (tab.lastUserSentence != snippet) {
                        tab.lastUserSentence = snippet
                        changed = true
                    }
                    if (reportedUrl.startsWith(GeckoRuntimeHolder.PI_WEB_ORIGIN) && tab.url != reportedUrl) {
                        tab.url = reportedUrl
                        changed = true
                    }
                    if (changed) {
                        emitSnapshotAndPersist()
                    }
                } else if (payload.optString("type") == "tabViewState") {
                    val stateJson = payload.optJSONObject("state")
                    if (stateJson != null) {
                        runCatching {
                            json.decodeFromString<TabViewState>(stateJson.toString())
                        }.onSuccess { parsed ->
                            if (parsed.url.startsWith(GeckoRuntimeHolder.PI_WEB_ORIGIN)) {
                                tab.url = parsed.url
                            }
                            tab.currentViewState = parsed
                            scheduleDebouncedPersist()
                        }
                    }
                } else if (payload.optString("type") == "webThemeChanged") {
                    val reported = AppThemePreference.fromIdOrNull(payload.optString("theme", ""))
                    if (reported != null) {
                        val changed = webThemeId != reported.id || !hasExplicitWebTheme
                        webThemeId = reported.id
                        hasExplicitWebTheme = true
                        if (changed) {
                            AppThemeHolder.setPreference(reported.id, markExplicit = true)
                            scope.launch {
                                preferencesStore.setThemePreference(reported.id)
                            }
                            // Propagate to any other open tabs so multi-tab themes stay aligned
                            val syncPayload = JSONObject()
                                .put("type", "setWebTheme")
                                .put("theme", reported.id)
                                .put("reload", true)
                                .put("preferWebIfUnset", false)
                            tabs.forEach { other ->
                                if (other !== tab) {
                                    runCatching { other.bridgePort?.postMessage(syncPayload) }
                                }
                            }
                        }
                    }
                }
                return null
            }
        }
        session.webExtensionController.setMessageDelegate(
            extension,
            delegate,
            GeckoRuntimeHolder.TAB_BRIDGE_APP_ID,
        )
    }

    private fun attachDelegates(tab: ManagedTab, session: GeckoSession) {
        session.promptDelegate = promptController

        runtimeHolder.installedExtension.value?.let { ext ->
            attachTabBridgeDelegate(tab, session, ext)
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                if (!url.isNullOrBlank() && url != "about:blank") {
                    tab.url = url
                    emitSnapshotAndPersist()
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tab.canGoBack = canGoBack
                emitSnapshot()
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tab.canGoForward = canGoForward
                emitSnapshot()
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny> {
                val uri = request.uri
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    mainHandler.post {
                        createTab(url = uri, select = true)
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String,
            ): GeckoResult<GeckoSession> {
                val childSession = createConfiguredSession()
                val childId = UUID.randomUUID().toString()
                val initialUrl = uri.ifBlank { GeckoRuntimeHolder.DEFAULT_PI_WEB_URL }
                createTabInternal(
                    id = childId,
                    url = initialUrl,
                    title = "Pi-Web",
                    customName = null,
                    lastUserSentence = "",
                    select = true,
                    loadImmediately = false,
                    existingSession = childSession,
                )
                emitSnapshotAndPersist()
                return GeckoResult.fromValue(childSession)
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    emitSnapshotAndPersist()
                }
            }

            override fun onCloseRequest(session: GeckoSession) {
                closeTab(tab.id)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                downloadManager.enqueueFromWebResponse(response)
            }

            override fun onCrash(session: GeckoSession) {
                logStore.appendHostLog("GeckoSession crashed on tab '${tab.toUiState().displayLabel}'; recovering...")
                tab.pendingRestoreState = tab.currentViewState
                tab.isCrashed = true
                tab.isLoading = false
                if (tab.id == activeTabId) {
                    runCatching { tab.session?.close() }
                    tab.session = null
                    tab.isCrashed = false
                    ensureSessionOpen(tab, loadUrl = true)
                    updateActiveSessionFlow()
                }
                emitSnapshot()
            }

            override fun onKill(session: GeckoSession) {
                logStore.appendHostLog("GeckoSession content process killed on tab '${tab.toUiState().displayLabel}'")
                tab.pendingRestoreState = tab.currentViewState
                tab.isCrashed = true
                tab.isLoading = false
                if (tab.id == activeTabId) {
                    runCatching { tab.session?.close() }
                    tab.session = null
                    tab.isCrashed = false
                    ensureSessionOpen(tab, loadUrl = true)
                    updateActiveSessionFlow()
                }
                emitSnapshot()
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.isLoading = true
                tab.progress = 10
                emitSnapshot()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress.coerceIn(0, 100)
                emitSnapshot()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.isLoading = false
                tab.progress = 100
                emitSnapshot()
            }
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int> {
                val isLocalPiWeb = perm.uri.startsWith(
                    "http://${BuildConfig.PI_WEB_HOST}:${BuildConfig.PI_WEB_PORT}",
                )
                val value = if (isLocalPiWeb) {
                    GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                } else {
                    GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                }
                return GeckoResult.fromValue(value)
            }
        }
    }

    private fun updateActiveSessionFlow() {
        val active = tabs.firstOrNull { it.id == activeTabId }
        _activeSession.value = active?.session
    }

    private fun emitSnapshot() {
        _snapshot.value = TabPoolSnapshot(
            tabs = tabs.map { it.toUiState() },
            activeTabId = activeTabId,
        )
    }

    private fun emitSnapshotAndPersist() {
        emitSnapshot()
        persistTabsNow()
    }

    private fun scheduleDebouncedPersist() {
        pendingPersistRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            pendingPersistRunnable = null
            persistTabsNow()
        }
        pendingPersistRunnable = r
        mainHandler.postDelayed(r, 800L)
    }

    private fun persistTabsNow() {
        pendingPersistRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingPersistRunnable = null
        val persisted = tabs.map { it.toPersistedRecord() }
        val activeId = activeTabId
        scope.launch {
            val encoded = json.encodeToString(persisted)
            preferencesStore.saveTabsState(encoded, activeId)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
