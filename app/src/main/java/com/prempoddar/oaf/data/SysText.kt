package com.prempoddar.oaf.data

import androidx.annotation.StringRes
import com.prempoddar.oaf.AppGraph
import java.util.Locale

/**
 * Words for the layers that have no Context of their own (file operations, archives, server
 * protocols): the string resource in the app's chosen language, read through the application
 * context [AppGraph] holds, re-wrapped each time so a language change is picked up at once.
 * [english] is the same sentence as a `%1$s`-style template; it is what unit tests (no
 * application) and any failure to read the resource fall back to, so callers keep working
 * exactly as they did with a plain English literal.
 */
object SysText {
    fun get(@StringRes res: Int, english: String, vararg args: Any): String = try {
        AppLocale.wrap(AppGraph.app).getString(res, *args)
    } catch (e: Exception) {
        if (args.isEmpty()) english else String.format(Locale.US, english, *args)
    }
}
