// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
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
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.piwebmobile.BuildConfig
import com.piwebmobile.i18n.AppLocale
import com.piwebmobile.i18n.LANGUAGE_TAG_AUTO
import com.piwebmobile.ui.theme.AppThemePreference
import com.piwebmobile.ui.theme.THEME_PREFERENCE_AUTO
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

enum class ScreenOrientationMode {
    LANDSCAPE,
    PORTRAIT,
    FREE,
}

const val MAX_FLOATING_CONTROLS_RATIO = 1f / 3f
const val MIN_WEB_ZOOM_PERCENT = 50
const val MAX_WEB_ZOOM_PERCENT = 200
const val DEFAULT_WEB_ZOOM_PERCENT = 100

data class AppSettings(
    val manifestUrl: String = BuildConfig.DEFAULT_ROOTFS_MANIFEST_URL,
    val proxy: ProxySettings = ProxySettings(),
    val keepWakeLock: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val hasEverUsedOneTimeSu: Boolean = false,
    val rootfsMeta: InstalledRootfsMeta = InstalledRootfsMeta(),
    val floatingControlsPortraitRatio: Float = 0f,
    val orientationMode: ScreenOrientationMode = ScreenOrientationMode.FREE,
    val webZoomPercent: Int = DEFAULT_WEB_ZOOM_PERCENT,
    val languageTag: String = LANGUAGE_TAG_AUTO,
    val themePreference: String = THEME_PREFERENCE_AUTO,
    val hasExplicitThemePreference: Boolean = false,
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
        val FLOATING_CONTROLS_PORTRAIT_RATIO = floatPreferencesKey("floating_controls_portrait_ratio")
        val SCREEN_ORIENTATION_MODE = stringPreferencesKey("screen_orientation_mode")
        val WEB_ZOOM_PERCENT = intPreferencesKey("web_zoom_percent")
        val APP_LANGUAGE_TAG = stringPreferencesKey("app_language_tag")
        val APP_THEME_PREFERENCE = stringPreferencesKey("app_theme_preference")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.APP_THEME_PREFERENCE]
        val storedManifestUrl = prefs[Keys.MANIFEST_URL]?.trim().orEmpty()
        AppSettings(
            manifestUrl = storedManifestUrl.ifEmpty { BuildConfig.DEFAULT_ROOTFS_MANIFEST_URL },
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
            floatingControlsPortraitRatio = (prefs[Keys.FLOATING_CONTROLS_PORTRAIT_RATIO] ?: 0f)
                .coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO),
            orientationMode = prefs[Keys.SCREEN_ORIENTATION_MODE]
                ?.let { raw -> runCatching { ScreenOrientationMode.valueOf(raw) }.getOrNull() }
                ?: ScreenOrientationMode.FREE,
            webZoomPercent = (prefs[Keys.WEB_ZOOM_PERCENT] ?: DEFAULT_WEB_ZOOM_PERCENT)
                .coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT),
            languageTag = AppLocale.fromTagOrNull(prefs[Keys.APP_LANGUAGE_TAG])?.tag ?: LANGUAGE_TAG_AUTO,
            themePreference = AppThemePreference.normalizeId(rawTheme),
            hasExplicitThemePreference = rawTheme != null,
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

    suspend fun setFloatingControlsPortraitRatio(ratio: Float) {
        dataStore.edit {
            it[Keys.FLOATING_CONTROLS_PORTRAIT_RATIO] = ratio.coerceIn(0f, MAX_FLOATING_CONTROLS_RATIO)
        }
    }

    suspend fun setOrientationMode(mode: ScreenOrientationMode) {
        dataStore.edit {
            it[Keys.SCREEN_ORIENTATION_MODE] = mode.name
        }
    }

    suspend fun setWebZoomPercent(percent: Int) {
        dataStore.edit {
            it[Keys.WEB_ZOOM_PERCENT] = percent.coerceIn(MIN_WEB_ZOOM_PERCENT, MAX_WEB_ZOOM_PERCENT)
        }
    }

    suspend fun setLanguageTag(tag: String) {
        val normalized = AppLocale.fromTagOrNull(tag)?.tag ?: LANGUAGE_TAG_AUTO
        dataStore.edit {
            it[Keys.APP_LANGUAGE_TAG] = normalized
        }
    }

    suspend fun setThemePreference(themeId: String) {
        val normalized = AppThemePreference.normalizeId(themeId)
        dataStore.edit {
            it[Keys.APP_THEME_PREFERENCE] = normalized
        }
    }
}
