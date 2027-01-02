// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pi-Web Mobile Contributors
// Subject to additional terms under GPL-3.0 Section 7(b) and 7(c); see ADDITIONAL_TERMS.
/**
 * Application localization state and system locale resolution aligned with upstream `agegr/pi-web`.
 *
 * Supported locales (exact parity with `agegr/pi-web/lib/i18n/locales.ts`):
 * - `en` (English — default fallback when system locale is unsupported)
 * - `zh-CN` (简体中文)
 * - `zh-TW` (繁體中文)
 * - `ko` (한국어)
 * - `ru` (Русский)
 * - `ar` (العربية, RTL)
 * - `fr` (Français)
 */
package com.piwebmobile.i18n

import android.content.res.Resources
import android.os.LocaleList
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val LANGUAGE_TAG_AUTO = "auto"

enum class AppLocale(
    val tag: String,
    val nativeLabel: String,
    val isRtl: Boolean = false,
) {
    EN("en", "English", isRtl = false),
    ZH_CN("zh-CN", "简体中文", isRtl = false),
    ZH_TW("zh-TW", "繁體中文", isRtl = false),
    KO("ko", "한국어", isRtl = false),
    RU("ru", "Русский", isRtl = false),
    AR("ar", "العربية", isRtl = true),
    FR("fr", "Français", isRtl = false),
    ;

    companion object {
        val ordered: List<AppLocale>
            get() = entries

        fun fromTagOrNull(tag: String?): AppLocale? {
            val cleaned = tag?.trim().orEmpty()
            if (cleaned.isEmpty() || cleaned.equals(LANGUAGE_TAG_AUTO, ignoreCase = true)) return null
            return entries.firstOrNull { it.tag.equals(cleaned, ignoreCase = true) }
        }

        /**
         * Resolves a prioritized list of BCP-47 language tags to one of the 7 supported locales.
         * Mirrors `resolveBrowserLocale` in upstream `agegr/pi-web/lib/i18n/locales.ts`,
         * falling back to English (`EN`) when no supported language matches.
         */
        fun resolveLanguageTags(tags: List<String>): AppLocale {
            for (raw in tags) {
                val normalized = raw.trim().replace('_', '-').lowercase(Locale.ROOT)
                if (normalized.isEmpty()) continue
                if (normalized == "en" || normalized.startsWith("en-")) return EN
                if (
                    normalized == "zh" ||
                    normalized == "zh-cn" || normalized.startsWith("zh-cn-") ||
                    normalized == "zh-sg" || normalized.startsWith("zh-sg-") ||
                    normalized == "zh-hans" || normalized.startsWith("zh-hans-")
                ) {
                    return ZH_CN
                }
                if (
                    normalized == "zh-tw" || normalized.startsWith("zh-tw-") ||
                    normalized == "zh-hk" || normalized.startsWith("zh-hk-") ||
                    normalized == "zh-mo" || normalized.startsWith("zh-mo-") ||
                    normalized == "zh-hant" || normalized.startsWith("zh-hant-")
                ) {
                    return ZH_TW
                }
                if (normalized.startsWith("zh-")) return ZH_CN
                if (normalized == "ko" || normalized.startsWith("ko-")) return KO
                if (normalized == "ru" || normalized.startsWith("ru-")) return RU
                if (normalized == "ar" || normalized.startsWith("ar-")) return AR
                if (normalized == "fr" || normalized.startsWith("fr-")) return FR
            }
            return EN
        }

        /**
         * Reads the device's prioritized system locale list and resolves it to a supported [AppLocale].
         */
        fun resolveSystemLocale(): AppLocale {
            val tags = buildList {
                val sysLocales = runCatching {
                    Resources.getSystem().configuration.locales
                }.getOrNull()
                if (sysLocales != null && !sysLocales.isEmpty) {
                    for (i in 0 until sysLocales.size()) {
                        add(sysLocales.get(i).toLanguageTag())
                    }
                }
                val defaultList = runCatching { LocaleList.getDefault() }.getOrNull()
                if (defaultList != null && !defaultList.isEmpty) {
                    for (i in 0 until defaultList.size()) {
                        add(defaultList.get(i).toLanguageTag())
                    }
                }
                runCatching { Locale.getDefault().toLanguageTag() }
                    .getOrNull()
                    ?.let { add(it) }
            }
            return resolveLanguageTags(tags)
        }
    }
}

/**
 * Process-wide localization holder allowing both Compose UI and non-UI components
 * (`EngineService`, `KeepAliveHelper`, `RootfsManager`, `WorkspaceTransferManager`, `WebTabManager`)
 * to react instantaneously to language changes without recreating Activity or killing sessions.
 */
object AppI18n {
    @Volatile
    private var configuredTag: String = LANGUAGE_TAG_AUTO

    private val _languageTag = MutableStateFlow(LANGUAGE_TAG_AUTO)
    val languageTag: StateFlow<String> = _languageTag.asStateFlow()

    private val _locale = MutableStateFlow(AppLocale.resolveSystemLocale())
    val locale: StateFlow<AppLocale> = _locale.asStateFlow()

    private val _strings = MutableStateFlow(stringsFor(_locale.value))
    val strings: StateFlow<AppStrings> = _strings.asStateFlow()

    fun currentLocale(): AppLocale = _locale.value

    fun strings(): AppStrings = _strings.value

    fun isAutoMode(): Boolean = AppLocale.fromTagOrNull(configuredTag) == null

    fun setLanguageTag(tag: String) {
        val normalized = AppLocale.fromTagOrNull(tag)?.tag ?: LANGUAGE_TAG_AUTO
        configuredTag = normalized
        _languageTag.value = normalized
        applyResolved(AppLocale.fromTagOrNull(normalized) ?: AppLocale.resolveSystemLocale())
    }

    fun refreshSystemLocale() {
        val resolved = AppLocale.fromTagOrNull(configuredTag) ?: AppLocale.resolveSystemLocale()
        applyResolved(resolved)
    }

    private fun applyResolved(target: AppLocale) {
        if (_locale.value != target) {
            _locale.value = target
            _strings.value = stringsFor(target)
        }
    }
}

val LocalAppLocale = staticCompositionLocalOf { AppI18n.currentLocale() }
val LocalAppStrings = staticCompositionLocalOf { AppI18n.strings() }

fun fmt(template: String, vararg params: Pair<String, Any?>): String {
    var result = template
    for ((key, value) in params) {
        result = result.replace("{$key}", value?.toString().orEmpty())
    }
    return result
}
