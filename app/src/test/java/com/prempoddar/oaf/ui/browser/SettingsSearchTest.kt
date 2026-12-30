package com.prempoddar.oaf.ui.browser

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.data.ThumbType
import org.junit.Test

class SettingsSearchTest {
    private val hits = settingsHits(
        OafSettings(), {}, {}, {}, {}, selfUpdate = true, onCheckUpdates = {}, onRestoreDefaults = {},
    )

    private fun titles(query: String) = settingsSearch(hits, query).map { it.title }

    @Test fun gapFindsSpacing() {
        assertThat(titles("gap")).contains("Spacing")
        assertThat(titles("spacing")).contains("Spacing")
        assertThat(titles("padding")).contains("Spacing")
    }

    @Test fun thumbnailSwitchesAreSearchable() {
        assertThat(titles("thumbnails")).containsAtLeast("Thumbnails", "Show thumbnails", "Pictures")
        assertThat(titles("photos")).contains("Pictures")
        assertThat(titles("excel")).contains("Spreadsheets")
        assertThat(titles("epub")).contains("E-book covers")
        assertThat(titles("font")).containsAtLeast("Font", "Fonts")
        for (type in ThumbType.entries) assertThat(titles(type.label)).contains(type.label)
    }

    @Test fun commonQueriesFindRelevantSettings() {
        assertThat(titles("folders first")).contains("Folders first")
        assertThat(titles("screen on")).contains("Keep screen on")
        assertThat(titles("dark")).containsAtLeast("Theme", "Appearance")
        assertThat(titles("grid")).containsAtLeast("Grid view", "Spacing")
        assertThat(titles("reset")).containsAtLeast("Restore defaults", "Reset appearance")
        assertThat(titles("update")).contains("Check for updates")
        assertThat(titles("hidden")).contains("Show hidden files")
        assertThat(titles("sort")).contains("Sort by")
        assertThat(titles("zebra")).isEmpty()
    }
}
