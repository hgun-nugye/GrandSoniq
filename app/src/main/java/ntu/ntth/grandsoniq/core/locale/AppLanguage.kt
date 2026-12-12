package ntu.ntth.grandsoniq.core.locale

import android.content.res.Resources
import java.util.Locale

/**
 * Ngôn ngữ giao diện được hệ thống hỗ trợ, đồng bộ với trường `USER_SETTINGS.language_code`.
 */
enum class AppLanguage(val code: String) {
    VI("vi"),
    EN("en");

    val locale: Locale
        get() = when (this) {
            VI -> Locale.forLanguageTag("vi")
            EN -> Locale.ENGLISH
        }

    companion object {
        const val DEFAULT_CODE = "vi"

        fun fromCode(raw: String?): AppLanguage =
            fromCodeOrNull(raw) ?: VI

        fun fromCodeOrNull(raw: String?): AppLanguage? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return when {
                normalized == "en" || normalized.startsWith("en-") || normalized.startsWith("en_") -> EN
                normalized == "vi" || normalized.startsWith("vi-") || normalized.startsWith("vi_") -> VI
                else -> null
            }
        }

        fun detectDeviceDefault(locale: Locale = systemDefaultLocale()): AppLanguage {
            val lang = locale.language.lowercase()
            val tag = locale.toLanguageTag().lowercase()
            return if (lang == "en" || tag.startsWith("en")) EN else VI
        }

        private fun systemDefaultLocale(): Locale {
            val sysLocales = runCatching { Resources.getSystem().configuration.locales }.getOrNull()
            if (sysLocales != null && !sysLocales.isEmpty) {
                return sysLocales[0]
            }
            return Locale.getDefault()
        }
    }
}
