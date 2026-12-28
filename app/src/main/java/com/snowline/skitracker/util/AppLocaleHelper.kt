package com.snowline.skitracker.util

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.snowline.skitracker.data.AppLanguage
import com.snowline.skitracker.data.PreferencesStore
import java.util.Locale

/**
 * Syncs in-app language selection with Android 13+ per-app locales (`LocaleManager`)
 * and provides an API 26–32 configuration-context fallback.
 */
object AppLocaleHelper {

    fun wrapContextForSavedLocale(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val prefs = base.getSharedPreferences("snowline_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("app_language", null) ?: return base
        val language = runCatching { AppLanguage.valueOf(raw) }.getOrDefault(AppLanguage.SYSTEM)
        val tag = language.tag ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
        }
        return base.createConfigurationContext(config)
    }

    fun applyLanguage(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            lm.applicationLocales = if (language.tag != null) {
                LocaleList.forLanguageTags(language.tag)
            } else {
                LocaleList.getEmptyLocaleList()
            }
        } else {
            val locale = if (language.tag != null) {
                Locale.forLanguageTag(language.tag)
            } else {
                Locale.getDefault()
            }
            Locale.setDefault(locale)
            context.findActivity()?.recreate()
        }
    }

    fun syncFromSystemIfNeeded(context: Context, store: PreferencesStore) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val lm = context.getSystemService(LocaleManager::class.java)
        val locales = lm.applicationLocales
        val systemChoice = if (locales.isEmpty) {
            AppLanguage.SYSTEM
        } else {
            val tag = locales.get(0).language.lowercase(Locale.ROOT)
            when {
                tag.startsWith("de") -> AppLanguage.GERMAN
                tag.startsWith("en") -> AppLanguage.ENGLISH
                else -> AppLanguage.SYSTEM
            }
        }
        if (store.state.value.appLanguage != systemChoice) {
            store.update { it.copy(appLanguage = systemChoice) }
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
