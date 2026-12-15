package com.prempoddar.oaf

/** Launcher long-press shortcuts. */
enum class ShortcutAction {
    SCAN, SEARCH, RECENTS;

    companion object {
        const val ACTION_SCAN = "com.prempoddar.oaf.action.SCAN"
        const val ACTION_SEARCH = "com.prempoddar.oaf.action.SEARCH"
        const val ACTION_RECENTS = "com.prempoddar.oaf.action.RECENTS"

        fun fromIntent(action: String?): ShortcutAction? = when (action) {
            ACTION_SCAN -> SCAN
            ACTION_SEARCH -> SEARCH
            ACTION_RECENTS -> RECENTS
            else -> null
        }
    }
}
