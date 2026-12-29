package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.platform.LocalConfiguration

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.data.SortBy
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Markers between groups of files, matching how they're sorted: A, B, C… by name; Today,
 * Yesterday, This week, then months by date; size bands by size; and the file type by type.
 */
object Sections {
    // Month names follow the current (app) locale; formatted per call so a language change shows.

    fun of(e: Entry, by: SortBy, foldersFirst: Boolean, now: Long = System.currentTimeMillis()): String {
        if (e.isDir && (foldersFirst || by == SortBy.SIZE || by == SortBy.TYPE)) return "Folders"
        return when (by) {
            SortBy.NAME -> letter(e.file.name)
            SortBy.DATE -> date(e.modified, now)
            SortBy.SIZE -> size(e.size)
            SortBy.TYPE -> e.file.extension.uppercase().ifEmpty { "No extension" }
        }
    }

    fun letter(name: String): String {
        val c = name.firstOrNull() ?: return "#"
        // "Élan" goes under E, as people would look for it.
        val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
        return when {
            base.isLetter() -> base.uppercase()
            c.isDigit() -> "0–9"
            else -> "#"
        }
    }

    fun date(at: Long, now: Long): String {
        val day = startOfDay(now)
        return when {
            at >= day -> "Today"
            at >= day - DAY -> "Yesterday"
            at >= day - 6 * DAY -> "This week"
            else -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(at)).replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }
    }

    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "1 GB and over"
        bytes >= 100L shl 20 -> "100 MB – 1 GB"
        bytes >= 10L shl 20 -> "10 – 100 MB"
        bytes >= 1L shl 20 -> "1 – 10 MB"
        bytes >= 100L shl 10 -> "100 KB – 1 MB"
        else -> "Under 100 KB"
    }

    private fun startOfDay(t: Long) = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private const val DAY = 24L * 60 * 60 * 1000
}

/** [list] in groups, each under its marker across the whole width; without markers unless [marked]. */
fun LazyGridScope.sectioned(list: List<Entry>, by: SortBy, foldersFirst: Boolean, marked: Boolean = true, content: @Composable (Entry) -> Unit) {
    if (!marked) { itemsIndexed(list, key = { i, e -> "$i:${e.file.path}" }) { _, e -> content(e) }; return }
    val now = System.currentTimeMillis()
    val labels = list.map { Sections.of(it, by, foldersFirst, now) }
    var start = 0
    while (start < list.size) {
        val label = labels[start]
        var end = start + 1
        while (end < list.size && labels[end] == label) end++
        val group = list.subList(start, end)
        item(key = "section:$start:$label", span = { GridItemSpan(maxLineSpan) }, contentType = "section") { SectionHeader(label, group.size) }
        // Index in the key: the same path can appear twice (search hits, duplicate entries).
        itemsIndexed(group, key = { i, e -> "${start + i}:${e.file.path}" }) { _, e -> content(e) }
        start = end
    }
}

/**
 * Where entry [index] of [list] sits in the sectioned grid, counting the header rows above it,
 * so scrolling to an entry doesn't land short by the number of sections before it.
 */
fun sectionedIndexOf(list: List<Entry>, index: Int, by: SortBy, foldersFirst: Boolean, marked: Boolean = true): Int {
    if (!marked || index < 0) return index
    val now = System.currentTimeMillis()
    var headers = 0
    var previous: String? = null
    for (i in 0..index.coerceAtMost(list.lastIndex)) {
        val label = Sections.of(list[i], by, foldersFirst, now)
        if (label != previous) { headers++; previous = label }
    }
    return index + headers
}

/**
 * [Sections.of] returns an English key (grouping compares keys, so they stay stable); the
 * header shows the localized text for the known keys and the key itself for letters,
 * extensions and month names.
 */
@Composable
private fun SectionHeader(label: String, count: Int) {
    val shown = when (label) {
        "Folders" -> stringResource(R.string.browser_folders_section)
        "No extension" -> stringResource(R.string.browser_no_extension)
        "Today" -> stringResource(R.string.browser_today)
        "Yesterday" -> stringResource(R.string.browser_yesterday)
        "This week" -> stringResource(R.string.browser_this_week)
        "1 GB and over" -> stringResource(R.string.browser_size_1gb_over)
        "100 MB – 1 GB" -> stringResource(R.string.browser_size_100mb_1gb)
        "10 – 100 MB" -> stringResource(R.string.browser_size_10_100mb)
        "1 – 10 MB" -> stringResource(R.string.browser_size_1_10mb)
        "100 KB – 1 MB" -> stringResource(R.string.browser_size_100kb_1mb)
        "Under 100 KB" -> stringResource(R.string.browser_size_under_100kb)
        "0–9" -> stringResource(R.string.browser_digits_section)
        else -> label
    }
    val countText = intText(LocalConfiguration.current.locales[0], count.toLong())
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
        Text(shown, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Text("  $countText", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
