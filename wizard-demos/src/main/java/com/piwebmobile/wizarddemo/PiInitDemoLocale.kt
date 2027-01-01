/**
 * 7-language localization table for the Pi-Web initialization page demo.
 *
 * No "Follow system" option is exposed in the selector: the system locale only chooses the
 * initial default language on startup.
 */
package com.piwebmobile.wizarddemo

import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

enum class DemoLocale(
    val tag: String,
    val nativeLabel: String,
    val isRtl: Boolean = false,
) {
    EN("en", "English"),
    ZH_CN("zh-CN", "简体中文"),
    ZH_TW("zh-TW", "繁體中文"),
    KO("ko", "한국어"),
    RU("ru", "Русский"),
    AR("ar", "العربية", isRtl = true),
    FR("fr", "Français"),
    ;

    companion object {
        fun resolveSystemDefault(): DemoLocale {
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
            for (raw in tags) {
                val n = raw.trim().replace('_', '-').lowercase(Locale.ROOT)
                if (n.isEmpty()) continue
                if (n == "en" || n.startsWith("en-")) return EN
                if (
                    n == "zh" || n == "zh-cn" || n.startsWith("zh-cn-") ||
                    n == "zh-sg" || n.startsWith("zh-sg-") ||
                    n == "zh-hans" || n.startsWith("zh-hans-")
                ) return ZH_CN
                if (
                    n == "zh-tw" || n.startsWith("zh-tw-") ||
                    n == "zh-hk" || n.startsWith("zh-hk-") ||
                    n == "zh-mo" || n.startsWith("zh-mo-") ||
                    n == "zh-hant" || n.startsWith("zh-hant-")
                ) return ZH_TW
                if (n.startsWith("zh-")) return ZH_CN
                if (n == "ko" || n.startsWith("ko-")) return KO
                if (n == "ru" || n.startsWith("ru-")) return RU
                if (n == "ar" || n.startsWith("ar-")) return AR
                if (n == "fr" || n.startsWith("fr-")) return FR
            }
            return EN
        }
    }
}

data class DemoCopy(
    val addressLabel: String,
    val addressPlaceholder: String,
    val importLabel: String,
    val importSelectedPrefix: String,
    val startLabel: String,
    val startingLabel: String,
    val languageLabel: String,
    val stFetch: String,
    val stVerify: String,
    val stExtract: String,
    val stEngine: String,
    val stAuth: String,
    val stLoadingWeb: String,
    val stReady: String,
    val webLoadedTitle: String,
    val webLoadedSub: String,
    val replayLabel: String,
)

fun copyFor(locale: DemoLocale): DemoCopy = when (locale) {
    DemoLocale.ZH_CN -> DemoCopy(
        addressLabel = "地址",
        addressPlaceholder = "输入 Rootfs 清单地址...",
        importLabel = "导入",
        importSelectedPrefix = "已选",
        startLabel = "启动",
        startingLabel = "启动中",
        languageLabel = "语言",
        stFetch = "正在获取 Rootfs 镜像 · 148.6 MB",
        stVerify = "正在校验 SHA-256 摘要...",
        stExtract = "正在解包 Debian Bookworm PRoot...",
        stEngine = "正在自动启动本地 Pi-Web 引擎...",
        stAuth = "正在完成无感 Cookie 鉴权...",
        stLoadingWeb = "正在加载 http://127.0.0.1:30141 ...",
        stReady = "已就绪 · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "已进入本地工作区 · http://127.0.0.1:30141（演示态）",
        replayLabel = "重新演示",
    )

    DemoLocale.ZH_TW -> DemoCopy(
        addressLabel = "位址",
        addressPlaceholder = "輸入 Rootfs 清單位址...",
        importLabel = "匯入",
        importSelectedPrefix = "已選",
        startLabel = "啟動",
        startingLabel = "啟動中",
        languageLabel = "語言",
        stFetch = "正在取得 Rootfs 映像檔 · 148.6 MB",
        stVerify = "正在驗證 SHA-256 摘要...",
        stExtract = "正在解包 Debian Bookworm PRoot...",
        stEngine = "正在自動啟動本地 Pi-Web 引擎...",
        stAuth = "正在完成無感 Cookie 驗證...",
        stLoadingWeb = "正在載入 http://127.0.0.1:30141 ...",
        stReady = "已就緒 · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "已進入本地工作區 · http://127.0.0.1:30141（展示態）",
        replayLabel = "重新展示",
    )

    DemoLocale.EN -> DemoCopy(
        addressLabel = "Address",
        addressPlaceholder = "Enter Rootfs manifest URL...",
        importLabel = "Import",
        importSelectedPrefix = "Selected",
        startLabel = "Start",
        startingLabel = "Starting",
        languageLabel = "Language",
        stFetch = "Fetching Rootfs archive · 148.6 MB",
        stVerify = "Verifying SHA-256 digest...",
        stExtract = "Extracting Debian Bookworm PRoot...",
        stEngine = "Auto-starting local Pi-Web engine...",
        stAuth = "Completing silent Cookie auth...",
        stLoadingWeb = "Loading http://127.0.0.1:30141 ...",
        stReady = "Ready · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "Entered local workspace · http://127.0.0.1:30141 (Demo)",
        replayLabel = "Replay",
    )

    DemoLocale.KO -> DemoCopy(
        addressLabel = "주소",
        addressPlaceholder = "Rootfs 매니페스트 URL 입력...",
        importLabel = "가져오기",
        importSelectedPrefix = "선택됨",
        startLabel = "시작",
        startingLabel = "시작 중",
        languageLabel = "언어",
        stFetch = "Rootfs 이미지 가져오는 중 · 148.6 MB",
        stVerify = "SHA-256 무결성 검증 중...",
        stExtract = "Debian Bookworm PRoot 압축 해제 중...",
        stEngine = "로컬 Pi-Web 엔진 자동 시작 중...",
        stAuth = "무음 쿠키 인증 처리 중...",
        stLoadingWeb = "http://127.0.0.1:30141 로드 중...",
        stReady = "준비 완료 · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "로컬 워크스페이스 진입 · http://127.0.0.1:30141 (데모)",
        replayLabel = "다시 재생",
    )

    DemoLocale.RU -> DemoCopy(
        addressLabel = "Адрес",
        addressPlaceholder = "Введите URL манифеста Rootfs...",
        importLabel = "Импорт",
        importSelectedPrefix = "Выбрано",
        startLabel = "Запуск",
        startingLabel = "Запуск",
        languageLabel = "Язык",
        stFetch = "Загрузка образа Rootfs · 148.6 MB",
        stVerify = "Проверка контрольной суммы SHA-256...",
        stExtract = "Распаковка Debian Bookworm PRoot...",
        stEngine = "Автозапуск локального движка Pi-Web...",
        stAuth = "Тихая Cookie-аутентификация...",
        stLoadingWeb = "Загрузка http://127.0.0.1:30141 ...",
        stReady = "Готово · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "Открыта рабочая область · http://127.0.0.1:30141 (Демо)",
        replayLabel = "Повторить",
    )

    DemoLocale.AR -> DemoCopy(
        addressLabel = "العنوان",
        addressPlaceholder = "أدخل رابط Rootfs manifest...",
        importLabel = "استيراد",
        importSelectedPrefix = "محدد",
        startLabel = "تشغيل",
        startingLabel = "جارٍ التشغيل",
        languageLabel = "اللغة",
        stFetch = "جارٍ تنزيل صورة Rootfs · 148.6 MB",
        stVerify = "جارٍ التحقق من SHA-256...",
        stExtract = "جارٍ فك حزمة Debian Bookworm PRoot...",
        stEngine = "جارٍ التشغيل التلقائي لمحرك Pi-Web...",
        stAuth = "جارٍ المصادقة الصامتة عبر ملفات الارتباط...",
        stLoadingWeb = "جارٍ تحميل http://127.0.0.1:30141 ...",
        stReady = "جاهز · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "تم الدخول إلى مساحة العمل · http://127.0.0.1:30141 (عرض)",
        replayLabel = "إعادة العرض",
    )

    DemoLocale.FR -> DemoCopy(
        addressLabel = "Adresse",
        addressPlaceholder = "URL du manifeste Rootfs...",
        importLabel = "Importer",
        importSelectedPrefix = "Sélectionné",
        startLabel = "Démarrer",
        startingLabel = "Démarrage",
        languageLabel = "Langue",
        stFetch = "Téléchargement de l'image Rootfs · 148.6 MB",
        stVerify = "Vérification SHA-256...",
        stExtract = "Extraction de Debian Bookworm PRoot...",
        stEngine = "Démarrage automatique du moteur Pi-Web...",
        stAuth = "Authentification Cookie silencieuse...",
        stLoadingWeb = "Chargement de http://127.0.0.1:30141 ...",
        stReady = "Prêt · 127.0.0.1:30141",
        webLoadedTitle = "PI-WEB",
        webLoadedSub = "Espace local ouvert · http://127.0.0.1:30141 (Démo)",
        replayLabel = "Rejouer",
    )
}
