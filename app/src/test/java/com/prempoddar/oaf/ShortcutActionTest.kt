package com.prempoddar.oaf

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ShortcutActionTest {
    @Test fun shortcutActionsMapToTheirIntents() {
        assertThat(ShortcutAction.fromIntent(ShortcutAction.ACTION_SCAN)).isEqualTo(ShortcutAction.SCAN)
        assertThat(ShortcutAction.fromIntent(ShortcutAction.ACTION_SEARCH)).isEqualTo(ShortcutAction.SEARCH)
        assertThat(ShortcutAction.fromIntent(ShortcutAction.ACTION_RECENTS)).isEqualTo(ShortcutAction.RECENTS)
    }

    @Test fun otherIntentsAreNotShortcuts() {
        assertThat(ShortcutAction.fromIntent(null)).isNull()
        assertThat(ShortcutAction.fromIntent("android.intent.action.MAIN")).isNull()
        assertThat(ShortcutAction.fromIntent("com.prempoddar.oaf.action.OTHER")).isNull()
    }
}
