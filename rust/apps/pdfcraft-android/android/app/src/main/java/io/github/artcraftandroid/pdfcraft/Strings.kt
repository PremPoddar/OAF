package io.github.artcraftandroid.pdfcraft

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/**
 * The app's text lives in `res/values/strings.xml` (a translation is a `values-<language>` copy
 * of it). Composables read it with `stringResource`; code with no Context of its own (the view
 * model, the engine's error messages) reads it here, in the language the app runs in.
 */
private lateinit var appContext: Context

internal fun initText(context: Context) {
    appContext = context.applicationContext
    wrapped = null
}

/**
 * [base] speaking the language the app runs in now. The application context is wrapped once,
 * when the process starts, so after the user switches language inside the app it still speaks
 * the old one; the host app keeps [Locale.getDefault] on the chosen language (OAF's AppLocale
 * sets it whenever it wraps a context), so re-wrap from that whenever it has moved on. The
 * wrapped context is cached per locale: messages are read on hot paths too.
 */
internal fun localizedContext(base: Context): Context {
    val locale = Locale.getDefault()
    val cached = wrapped
    if (cached != null && cached.first == locale && cached.second === base) return cached.third
    if (base.resources.configuration.locales[0].language == locale.language) return base
    val config = Configuration(base.resources.configuration)
    config.setLocales(LocaleList(locale))
    config.setLayoutDirection(locale)
    val context = base.createConfigurationContext(config)
    wrapped = Triple(locale, base, context)
    return context
}

@Volatile
private var wrapped: Triple<Locale, Context, Context>? = null

/** The string [id], formatted with [args]. */
fun text(@StringRes id: Int, vararg args: Any): String = localizedContext(appContext).getString(id, *args)

/** The plural string [id] for [count], formatted with [args]. */
fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String =
    localizedContext(appContext).resources.getQuantityString(id, count, *args)
