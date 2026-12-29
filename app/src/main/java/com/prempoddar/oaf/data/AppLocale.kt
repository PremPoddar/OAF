package com.prempoddar.oaf.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

/** The language OAF itself speaks, whatever the phone is set to. */
enum class AppLanguage { SYSTEM, ENGLISH, PERSIAN }

/**
 * The chosen language, kept in plain preferences so it can be read synchronously in
 * attachBaseContext, before DataStore could answer. Prefs mirrors the same choice in the
 * settings flow for the UI; this file is what actually wraps contexts.
 */
object AppLocale {
    private const val PREFS = "oaf_locale"
    private const val KEY = "language"

    fun get(context: Context): AppLanguage {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        return AppLanguage.entries.firstOrNull { it.name == name } ?: AppLanguage.SYSTEM
    }

    fun set(context: Context, lang: AppLanguage) {
        // Committed, not applied: the activity is recreated straight after choosing.
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, lang.name).commit()
    }

    /** [context] speaking the chosen language (and reading right-to-left for Persian). */
    fun wrap(context: Context): Context {
        val locale = when (get(context)) {
            // Back to the phone's own language: undo any earlier setDefault, too.
            AppLanguage.SYSTEM -> {
                Locale.setDefault(Resources.getSystem().configuration.locales[0])
                return context
            }
            AppLanguage.ENGLISH -> Locale("en")
            AppLanguage.PERSIAN -> Locale("fa", "IR")
        }
        // Default-locale formatters (file sizes, dates) follow the chosen language too.
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }

    /**
     * Re-assert the chosen language on [context]'s resources. Creating the first WebView
     * makes Chromium reset the app's locale to the phone's (a long-standing Android bug),
     * which would flip OAF back to the system language mid-session; call this right after
     * every WebView is created.
     */
    fun reapply(context: Context) {
        val locale = when (get(context)) {
            AppLanguage.SYSTEM -> return
            AppLanguage.ENGLISH -> Locale("en")
            AppLanguage.PERSIAN -> Locale("fa", "IR")
        }
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        @Suppress("DEPRECATION")
        context.resources.updateConfiguration(config, context.resources.displayMetrics)
    }
}
