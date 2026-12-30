/**
 * Jetpack DataStore persistence layer for app settings, proxy config, Rootfs metadata,
 * persisted GeckoView tabs, and Path B one-time `su` usage tracking.
 */
package com.piwebmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.piwebmobile.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.piMobileDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pi_web_mobile_prefs",
)

data class ProxySettings(
    val httpProxy: String = "",
    val httpsProxy: String = "",
    val noProxy: String = "127.0.0.1,localhost",
) {
    fun toEnvironmentMap(): Map<String, String> = buildMap {
        val http = httpProxy.trim()
        val https = httpsProxy.trim()
        val bypass = noProxy.trim().ifEmpty { "127.0.0.1,localhost" }
        if (http.isNotEmpty()) {
            put("HTTP_PROXY", http)
            put("http_proxy", http)
        }
        if (https.isNotEmpty()) {
            put("HTTPS_PROXY", https)
            put("https_proxy", https)
        }
        if (http.isNotEmpty() || https.isNotEmpty()) {
            put("NO_PROXY", bypass)
            put("no_proxy", bypass)
        }
    }
}

data class InstalledRootfsMeta(
    val rootfsVersion: String = "",
    val piWebVersion: String = "",
    val nodeVersion: String = "",
    val sha256: String = "",
    val installedAtEpochMs: Long = 0L,
)

data class AppSettings(
    val manifestUrl: String = BuildConfig.DEFAULT_ROOTFS_MANIFEST_URL,
    val proxy: ProxySettings = ProxySettings(),
    val keepWakeLock: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val hasEverUsedOneTimeSu: Boolean = false,
    val rootfsMeta: InstalledRootfsMeta = InstalledRootfsMeta(),
    val floatingControlsOffsetDp: Float = 0f,
)

class PreferencesStore(context: Context) {
    private val dataStore = context.applicationContext.piMobileDataStore

    private object Keys {
        val MANIFEST_URL = stringPreferencesKey("manifest_url")
        val HTTP_PROXY = stringPreferencesKey("http_proxy")
        val HTTPS_PROXY = stringPreferencesKey("https_proxy")
        val NO_PROXY = stringPreferencesKey("no_proxy")
        val KEEP_WAKE_LOCK = booleanPreferencesKey("keep_wake_lock")
        val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
        val HAS_EVER_USED_ONE_TIME_SU = booleanPreferencesKey("has_ever_used_one_time_su")
        val ROOTFS_VERSION = stringPreferencesKey("rootfs_version")
        val PI_WEB_VERSION = stringPreferencesKey("pi_web_version")
        val NODE_VERSION = stringPreferencesKey("node_version")
        val ROOTFS_SHA256 = stringPreferencesKey("rootfs_sha256")
        val ROOTFS_INSTALLED_AT = stringPreferencesKey("rootfs_installed_at")
        val SAVED_TABS_JSON = stringPreferencesKey("saved_tabs_json")
        val ACTIVE_TAB_ID = stringPreferencesKey("active_tab_id")
        val FLOATING_CONTROLS_OFFSET_DP = floatPreferencesKey("floating_controls_offset_dp")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            manifestUrl = prefs[Keys.MANIFEST_URL] ?: BuildConfig.DEFAULT_ROOTFS_MANIFEST_URL,
            proxy = ProxySettings(
                httpProxy = prefs[Keys.HTTP_PROXY].orEmpty(),
                httpsProxy = prefs[Keys.HTTPS_PROXY].orEmpty(),
                noProxy = prefs[Keys.NO_PROXY] ?: "127.0.0.1,localhost",
            ),
            keepWakeLock = prefs[Keys.KEEP_WAKE_LOCK] ?: true,
            autoStartOnBoot = prefs[Keys.AUTO_START_ON_BOOT] ?: false,
            hasEverUsedOneTimeSu = prefs[Keys.HAS_EVER_USED_ONE_TIME_SU] ?: false,
            rootfsMeta = InstalledRootfsMeta(
                rootfsVersion = prefs[Keys.ROOTFS_VERSION].orEmpty(),
                piWebVersion = prefs[Keys.PI_WEB_VERSION].orEmpty(),
                nodeVersion = prefs[Keys.NODE_VERSION].orEmpty(),
                sha256 = prefs[Keys.ROOTFS_SHA256].orEmpty(),
                installedAtEpochMs = prefs[Keys.ROOTFS_INSTALLED_AT]?.toLongOrNull() ?: 0L,
            ),
            floatingControlsOffsetDp = (prefs[Keys.FLOATING_CONTROLS_OFFSET_DP] ?: 0f).coerceAtLeast(0f),
        )
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    suspend fun setManifestUrl(url: String) {
        dataStore.edit { it[Keys.MANIFEST_URL] = url.trim() }
    }

    suspend fun setProxySettings(proxy: ProxySettings) {
        dataStore.edit {
            it[Keys.HTTP_PROXY] = proxy.httpProxy.trim()
            it[Keys.HTTPS_PROXY] = proxy.httpsProxy.trim()
            it[Keys.NO_PROXY] = proxy.noProxy.trim().ifEmpty { "127.0.0.1,localhost" }
        }
    }

    suspend fun setKeepWakeLock(enabled: Boolean) {
        dataStore.edit { it[Keys.KEEP_WAKE_LOCK] = enabled }
    }

    suspend fun setAutoStartOnBoot(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_START_ON_BOOT] = enabled }
    }

    suspend fun setHasEverUsedOneTimeSu(used: Boolean) {
        dataStore.edit { it[Keys.HAS_EVER_USED_ONE_TIME_SU] = used }
    }

    suspend fun saveInstalledRootfsMeta(meta: InstalledRootfsMeta) {
        dataStore.edit {
            it[Keys.ROOTFS_VERSION] = meta.rootfsVersion
            it[Keys.PI_WEB_VERSION] = meta.piWebVersion
            it[Keys.NODE_VERSION] = meta.nodeVersion
            it[Keys.ROOTFS_SHA256] = meta.sha256
            it[Keys.ROOTFS_INSTALLED_AT] = meta.installedAtEpochMs.toString()
        }
    }

    suspend fun loadSavedTabsState(): Pair<String?, String?> {
        val prefs = dataStore.data.first()
        return prefs[Keys.SAVED_TABS_JSON] to prefs[Keys.ACTIVE_TAB_ID]
    }

    suspend fun saveTabsState(tabsJson: String, activeTabId: String?) {
        dataStore.edit {
            it[Keys.SAVED_TABS_JSON] = tabsJson
            if (activeTabId != null) {
                it[Keys.ACTIVE_TAB_ID] = activeTabId
            } else {
                it.remove(Keys.ACTIVE_TAB_ID)
            }
        }
    }

    suspend fun setFloatingControlsOffsetDp(offsetDp: Float) {
        dataStore.edit {
            it[Keys.FLOATING_CONTROLS_OFFSET_DP] = offsetDp.coerceAtLeast(0f)
        }
    }
}
