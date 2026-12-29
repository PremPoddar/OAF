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
 * attachBaseContext, before DataStore could answer. This is the one place the choice
 * is stored; the settings screen reads it from here too.
 */
object AppLocale {
    private const val PREFS = "oaf_locale"
    private const val KEY = "language"

    fun get(context: Context): AppLanguage {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        return AppLanguage.entries.firstOrNull { it.name == name } ?: AppLanguage.SYSTEM
    }

    /** Store [lang]; false when the write to disk failed (the choice still holds in memory). */
    fun set(context: Context, lang: AppLanguage): Boolean {
        // Committed, not applied: the activity is recreated straight after choosing, and the
        // choice must survive the process dying in between.
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.edit().putString(KEY, lang.name).commit()) return true
        // The disk write failed; queue another one rather than silently losing the choice.
        prefs.edit().putString(KEY, lang.name).apply()
        return false
    }

    /** The locales [lang] speaks: the phone's own list for SYSTEM. */
    private fun localesFor(lang: AppLanguage): LocaleList = when (lang) {
        AppLanguage.SYSTEM -> Resources.getSystem().configuration.locales
        AppLanguage.ENGLISH -> LocaleList(Locale("en"))
        AppLanguage.PERSIAN -> LocaleList(Locale("fa", "IR"))
    }

    /** [context] speaking the chosen language (and reading right-to-left for Persian). */
    fun wrap(context: Context): Context {
        val locales = localesFor(get(context))
        // Default-locale formatters (file sizes, dates) follow the chosen language too.
        Locale.setDefault(locales[0])
        // Always a fresh wrap, SYSTEM included: [context] may already be wrapped in an
        // earlier choice (the application context after switching back to the phone's
        // language), and returning it as-is would keep speaking that language.
        val config = Configuration(context.resources.configuration)
        config.setLocales(locales)
        config.setLayoutDirection(locales[0])
        return context.createConfigurationContext(config)
    }

    /**
     * Re-assert the chosen language on [context]'s resources. Creating the first WebView
     * makes Chromium reset the app's locale to the phone's (a long-standing Android bug),
     * which would flip OAF back to the system language mid-session; call this right after
     * every WebView is created.
     */
    fun reapply(context: Context) {
        val locales = localesFor(get(context))
        Locale.setDefault(locales[0])
        val config = Configuration(context.resources.configuration)
        config.setLocales(locales)
        config.setLayoutDirection(locales[0])
        @Suppress("DEPRECATION")
        context.resources.updateConfiguration(config, context.resources.displayMetrics)
    }
}
