package com.prempoddar.oaf.data

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.format.FileKind
import org.junit.Test

class SearchFiltersTest {
    private val now = 1_000_000_000L
    private val day = 86_400_000L
    private val mb = 1_048_576L

    @Test fun typeFiltersCoverEachFamily() {
        assertThat(SearchFilter(type = SearchType.DOCUMENTS).matches(FileKind.PDF, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.DOCUMENTS).matches(FileKind.MARKDOWN, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.DOCUMENTS).matches(FileKind.IMAGE, 10, now, now)).isFalse()
        assertThat(SearchFilter(type = SearchType.SPREADSHEETS).matches(FileKind.CSV, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.SLIDES).matches(FileKind.PPTX, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.IMAGES).matches(FileKind.SVG, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.AUDIO).matches(FileKind.AUDIO, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.VIDEO).matches(FileKind.VIDEO, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.ARCHIVES).matches(FileKind.ZIP, 10, now, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.OTHER).matches(FileKind.APK, 10, now, now)).isTrue()
        assertThat(SearchFilter().matches(null, 0, 0, now)).isTrue()
        assertThat(SearchFilter(type = SearchType.IMAGES).matches(null, 0, now, now)).isFalse()
    }

    @Test fun dateFiltersMeasureAgeFromNow() {
        assertThat(SearchFilter(date = SearchDate.DAY).matches(FileKind.TEXT, 0, now - day + 1, now)).isTrue()
        assertThat(SearchFilter(date = SearchDate.DAY).matches(FileKind.TEXT, 0, now - day, now)).isTrue()
        assertThat(SearchFilter(date = SearchDate.DAY).matches(FileKind.TEXT, 0, now - day - 1, now)).isFalse()
        assertThat(SearchFilter(date = SearchDate.WEEK).matches(FileKind.TEXT, 0, now - 3 * day, now)).isTrue()
        assertThat(SearchFilter(date = SearchDate.WEEK).matches(FileKind.TEXT, 0, now - 8 * day, now)).isFalse()
        assertThat(SearchFilter(date = SearchDate.MONTH).matches(FileKind.TEXT, 0, now - 20 * day, now)).isTrue()
        assertThat(SearchFilter(date = SearchDate.MONTH).matches(FileKind.TEXT, 0, now - 31 * day, now)).isFalse()
        assertThat(SearchFilter(date = SearchDate.ANY).matches(FileKind.TEXT, 0, 0, now)).isTrue()
    }

    @Test fun sizeFiltersUseExclusiveUpperBounds() {
        assertThat(SearchFilter(size = SearchSize.SMALL).matches(FileKind.TEXT, mb - 1, now, now)).isTrue()
        assertThat(SearchFilter(size = SearchSize.SMALL).matches(FileKind.TEXT, mb, now, now)).isFalse()
        assertThat(SearchFilter(size = SearchSize.MEDIUM).matches(FileKind.TEXT, mb, now, now)).isTrue()
        assertThat(SearchFilter(size = SearchSize.MEDIUM).matches(FileKind.TEXT, 10 * mb - 1, now, now)).isTrue()
        assertThat(SearchFilter(size = SearchSize.MEDIUM).matches(FileKind.TEXT, 10 * mb, now, now)).isFalse()
        assertThat(SearchFilter(size = SearchSize.LARGE).matches(FileKind.TEXT, 10 * mb, now, now)).isTrue()
        assertThat(SearchFilter(size = SearchSize.ANY).matches(FileKind.TEXT, 0, now, now)).isTrue()
    }

    @Test fun filtersCombineAndKnowWhenActive() {
        val filter = SearchFilter(SearchType.IMAGES, SearchDate.WEEK, SearchSize.SMALL)
        assertThat(filter.active).isTrue()
        assertThat(filter.matches(FileKind.IMAGE, mb / 2, now - day, now)).isTrue()
        assertThat(filter.matches(FileKind.IMAGE, mb, now - day, now)).isFalse()
        assertThat(filter.matches(FileKind.VIDEO, mb / 2, now - day, now)).isFalse()
        assertThat(SearchFilter().active).isFalse()
    }

    @Test fun recentSearchesTrimDedupeAndCap() {
        assertThat(addRecentSearch(emptyList(), "  ")).isEmpty()
        val added = addRecentSearch(listOf("budget", "notes"), "  budget  ")
        assertThat(added).containsExactly("budget", "notes").inOrder()
        assertThat(addRecentSearch(listOf("Budget", "notes"), "budget")).containsExactly("budget", "notes").inOrder()
        assertThat(addRecentSearch(listOf("a", "b", "c"), "d", limit = 3)).containsExactly("d", "a", "b").inOrder()
        assertThat(addRecentSearch(listOf("a"), "b", limit = 0)).containsExactly("a")
    }
}
