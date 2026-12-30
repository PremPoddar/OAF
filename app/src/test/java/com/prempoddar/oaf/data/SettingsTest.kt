package com.prempoddar.oaf.data

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.ui.design.Appearance
import org.junit.Test

class SettingsTest {
    @Test fun restoreDefaultsKeepsFilesAndHistory() {
        val recents = listOf(Recent("content://a", "a.txt", "TEXT", 5, 2))
        val old = OafSettings(
            appearance = Appearance(dusk = true, gridSpacing = 18),
            sort = SortBy.SIZE, descending = true, viewerMode = Appearance.Mode.DARK,
            showHidden = true, grid = false, foldersFirst = false, confirmDelete = false,
            recents = recents, favourites = listOf("content://fav"),
            sorts = mapOf("folders" to (SortBy.DATE to true)),
            recentSearches = listOf("report"), autoUpdate = false,
        )
        val fresh = old.restoredDefaults()
        assertThat(fresh).isEqualTo(
            OafSettings(recents = recents, favourites = listOf("content://fav"), recentSearches = listOf("report")),
        )
        assertThat(fresh.showHidden).isFalse()
        assertThat(fresh.grid).isTrue()
        assertThat(fresh.appearance).isEqualTo(Appearance())
    }

    @Test fun defaultsKeepScreenOnAndLeaveFoldersUnpinned() {
        val fresh = OafSettings()
        assertThat(fresh.keepScreenOn).isTrue()
        assertThat(fresh.foldersFirst).isFalse()
    }
}
