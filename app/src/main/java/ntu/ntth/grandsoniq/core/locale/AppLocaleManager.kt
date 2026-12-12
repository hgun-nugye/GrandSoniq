package ntu.ntth.grandsoniq.core.locale

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ntu.ntth.grandsoniq.core.database.UserPreferences
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ContextWrapper giữ nguyên chuỗi baseContext (bao gồm Activity / RegistryOwner)
 * nhưng cung cấp Resources theo ngôn ngữ người dùng chọn để UI Compose cập nhật ngay lập tức.
 */
private class LocalizedContextWrapper(
    base: Context,
    private val localizedResources: Resources
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
    override fun getAssets(): AssetManager = localizedResources.assets
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        baseContext.createConfigurationContext(overrideConfiguration)
}

/**
 * Điều phối ngôn ngữ hiện tại toàn ứng dụng (`vi` | `en`) từ DataStore và đồng bộ với Firebase.
 */
@Singleton
class AppLocaleManager @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val userPreferences: UserPreferences
) {
    private val _currentLanguage = MutableStateFlow(readBootLanguageOrDetect(appContext))
    val currentLanguage: StateFlow<AppLanguage> = _currentLanguage.asStateFlow()

    @Volatile
    private var cachedAppLocalizedContext: Context = buildConfigurationContext(
        appContext,
        _currentLanguage.value
    )

    init {
        Locale.setDefault(_currentLanguage.value.locale)
    }

    fun currentLanguageValue(): AppLanguage = _currentLanguage.value

    suspend fun initializeFromStorage(): AppLanguage {
        val detected = AppLanguage.detectDeviceDefault()
        val resolvedCode = userPreferences.getOrInitializeLanguageCode(detected.code)
        val resolved = AppLanguage.fromCode(resolvedCode)
        applyInMemory(resolved)
        return resolved
    }

    suspend fun setLanguage(language: AppLanguage) {
        applyInMemory(language)
        userPreferences.setLanguageCode(language.code)
    }

    fun applyInMemory(language: AppLanguage) {
        Locale.setDefault(language.locale)
        writeBootLanguage(appContext, language)
        cachedAppLocalizedContext = buildConfigurationContext(appContext, language)
        _currentLanguage.value = language
    }

    fun localizedContext(base: Context = appContext): Context {
        val lang = _currentLanguage.value
        val configContext = buildConfigurationContext(base, lang)
        return LocalizedContextWrapper(base, configContext.resources)
    }

    fun getString(@StringRes resId: Int, vararg formatArgs: Any): String {
        val res = cachedAppLocalizedContext.resources
        return if (formatArgs.isEmpty()) res.getString(resId) else res.getString(resId, *formatArgs)
    }

    companion object {
        private const val BOOT_PREFS_NAME = "grandsoniq_locale_boot"
        private const val KEY_LANGUAGE_CODE = "language_code"

        fun wrapBaseContext(base: Context): Context {
            val language = readBootLanguageOrDetect(base)
            Locale.setDefault(language.locale)
            val config = Configuration(base.resources.configuration).apply {
                setLocale(language.locale)
                setLayoutDirection(language.locale)
            }
            return base.createConfigurationContext(config)
        }

        private fun buildConfigurationContext(base: Context, language: AppLanguage): Context {
            val config = Configuration(base.resources.configuration).apply {
                setLocale(language.locale)
                setLayoutDirection(language.locale)
            }
            return base.createConfigurationContext(config)
        }

        internal fun readBootLanguageOrDetect(context: Context): AppLanguage {
            val stored = runCatching {
                context.getSharedPreferences(BOOT_PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_LANGUAGE_CODE, null)
            }.getOrNull()
            return AppLanguage.fromCodeOrNull(stored) ?: AppLanguage.detectDeviceDefault()
        }

        internal fun writeBootLanguage(context: Context, language: AppLanguage) {
            runCatching {
                context.getSharedPreferences(BOOT_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit { putString(KEY_LANGUAGE_CODE, language.code) }
            }
        }
    }
}
