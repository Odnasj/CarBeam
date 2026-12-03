package dev.caraalink.settings

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import dev.caraalink.R
import java.util.Locale

enum class AppLanguage(
    val tag: String,
    val badge: String,
    val nativeName: String,
    val localizedNameRes: Int,
) {
    EN("en", "EN", "English", R.string.lang_en),
    ES("es", "ES", "Español", R.string.lang_es),
    AR("ar", "AR", "العربية", R.string.lang_ar),
    FR("fr", "FR", "Français", R.string.lang_fr),
    PT("pt", "PT", "Português", R.string.lang_pt),
    DE("de", "DE", "Deutsch", R.string.lang_de),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            val normalized = tag?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')
            return entries.firstOrNull { it.tag == normalized } ?: EN
        }

        fun activeLanguage(context: Context): AppLanguage {
            val appLocales = AppCompatDelegate.getApplicationLocales()
            if (!appLocales.isEmpty) {
                val tag = appLocales[0]?.toLanguageTag()
                if (!tag.isNullOrBlank()) return fromTag(tag)
            }
            val saved = AppSettings.languageTag(context)
            if (saved.isNotBlank()) return fromTag(saved)
            return fromTag(Locale.getDefault().language)
        }

        fun apply(context: Context, language: AppLanguage) {
            AppSettings.setLanguageTag(context, language.tag)
            val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            if (currentTags != language.tag) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
            }
        }

        fun wrapServiceContext(base: Context): Context {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
            val tag = AppSettings.languageTag(base)
            if (tag.isBlank()) return base
            val locale = Locale.forLanguageTag(tag)
            val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
            return base.createConfigurationContext(config)
        }
    }
}
