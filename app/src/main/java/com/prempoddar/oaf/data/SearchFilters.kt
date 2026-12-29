package com.prempoddar.oaf.data

import androidx.annotation.StringRes
import com.prempoddar.oaf.R
import com.prempoddar.oaf.format.FileKind

enum class SearchType(val label: String, @StringRes val labelRes: Int) {
    DOCUMENTS("Documents", R.string.core_search_type_documents),
    SPREADSHEETS("Spreadsheets", R.string.core_thumb_sheets),
    SLIDES("Slides", R.string.core_search_type_slides),
    IMAGES("Images", R.string.core_search_type_images),
    AUDIO("Audio", R.string.core_kind_audio),
    VIDEO("Video", R.string.core_kind_video),
    ARCHIVES("Archives", R.string.core_search_type_archives),
    OTHER("Other", R.string.core_search_type_other),
}

enum class SearchDate(val label: String, @StringRes val labelRes: Int, val within: Long) {
    ANY("Any time", R.string.core_search_date_any, Long.MAX_VALUE),
    DAY("Today", R.string.core_search_date_today, 86_400_000L),
    WEEK("This week", R.string.core_search_date_week, 7 * 86_400_000L),
    MONTH("This month", R.string.core_search_date_month, 30 * 86_400_000L),
}

enum class SearchSize(val label: String, @StringRes val labelRes: Int) {
    ANY("Any size", R.string.core_search_size_any),
    SMALL("Under 1 MB", R.string.core_search_size_small),
    MEDIUM("1 to 10 MB", R.string.core_search_size_medium),
    LARGE("Over 10 MB", R.string.core_search_size_large),
}

data class SearchFilter(
    val type: SearchType? = null,
    val date: SearchDate = SearchDate.ANY,
    val size: SearchSize = SearchSize.ANY,
) {
    val active: Boolean get() = type != null || date != SearchDate.ANY || size != SearchSize.ANY

    fun matches(kind: FileKind?, size: Long, modified: Long, now: Long): Boolean {
        if (type != null && !type.matches(kind)) return false
        if (date != SearchDate.ANY && now - modified > date.within) return false
        return when (this.size) {
            SearchSize.ANY -> true
            SearchSize.SMALL -> size < MB
            SearchSize.MEDIUM -> size >= MB && size < 10 * MB
            SearchSize.LARGE -> size >= 10 * MB
        }
    }

    private fun SearchType.matches(kind: FileKind?): Boolean {
        val family = kind?.family
        return when (this) {
            SearchType.DOCUMENTS -> family == FileKind.Family.DOCUMENT || family == FileKind.Family.TEXT
            SearchType.SPREADSHEETS -> family == FileKind.Family.SHEET
            SearchType.SLIDES -> family == FileKind.Family.SLIDES
            SearchType.IMAGES -> family == FileKind.Family.IMAGE
            SearchType.AUDIO -> kind == FileKind.AUDIO
            SearchType.VIDEO -> kind == FileKind.VIDEO
            SearchType.ARCHIVES -> family == FileKind.Family.ARCHIVE
            SearchType.OTHER -> family == FileKind.Family.OTHER
        }
    }

    private companion object {
        const val MB = 1_048_576L
    }
}

const val MAX_RECENT_SEARCHES = 8

fun addRecentSearch(existing: List<String>, query: String, limit: Int = MAX_RECENT_SEARCHES): List<String> {
    val trimmed = query.trim()
    if (trimmed.isEmpty() || limit <= 0) return existing
    return (listOf(trimmed) + existing.filterNot { it.equals(trimmed, ignoreCase = true) }).take(limit)
}
