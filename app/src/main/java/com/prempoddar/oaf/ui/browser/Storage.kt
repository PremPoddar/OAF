package com.prempoddar.oaf.ui.browser

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import java.io.File

/** A storage root or quick folder. [label] stays English for logic; [labelRes] is what screens show. */
data class Root(val label: String, val dir: File, @androidx.annotation.StringRes val labelRes: Int? = null)

object Storage {
    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { Environment.isExternalStorageManager() }.getOrDefault(false) else true

    fun roots(context: Context): List<Root> {
        val primary = Environment.getExternalStorageDirectory()
        val out = mutableListOf(Root("Phone", primary, com.prempoddar.oaf.R.string.browser_root_phone))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.getSystemService(StorageManager::class.java).storageVolumes
                .filter { !it.isPrimary && it.directory != null }
                .forEach { val desc = it.getDescription(context); out += Root(desc ?: "SD card", it.directory!!, if (desc == null) com.prempoddar.oaf.R.string.browser_root_sd_card else null) }
        }
        return out
    }

    fun quickFolders(): List<Root> = listOf(
        Triple("Download", Environment.DIRECTORY_DOWNLOADS, com.prempoddar.oaf.R.string.browser_quick_download),
        Triple("Documents", Environment.DIRECTORY_DOCUMENTS, com.prempoddar.oaf.R.string.browser_quick_documents),
        Triple("Pictures", Environment.DIRECTORY_PICTURES, com.prempoddar.oaf.R.string.browser_quick_pictures),
        Triple("Camera", Environment.DIRECTORY_DCIM, com.prempoddar.oaf.R.string.browser_quick_camera),
        Triple("Music", Environment.DIRECTORY_MUSIC, com.prempoddar.oaf.R.string.browser_quick_music),
        Triple("Movies", Environment.DIRECTORY_MOVIES, com.prempoddar.oaf.R.string.browser_quick_movies),
    ).map { (label, d, labelRes) -> Root(label, Environment.getExternalStoragePublicDirectory(d), labelRes) }.filter { it.dir.isDirectory }

    data class Usage(val total: Long, val free: Long, val images: Long, val video: Long, val audio: Long, val documents: Long)

    /** How the phone's storage is used, from MediaStore (fast) rather than walking every folder. */
    fun usage(context: Context): Usage {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        fun sum(uri: android.net.Uri, selection: String? = null): Long = runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), selection, null, null)?.use { c ->
                var s = 0L
                while (c.moveToNext()) s += c.getLong(0)
                s
            } ?: 0L
        }.getOrDefault(0L)
        val docMimes = "(${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'application/%' OR ${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'text/%')"
        return Usage(
            total = stat.totalBytes, free = stat.availableBytes,
            images = sum(MediaStore.Images.Media.EXTERNAL_CONTENT_URI),
            video = sum(MediaStore.Video.Media.EXTERNAL_CONTENT_URI),
            audio = sum(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI),
            documents = sum(MediaStore.Files.getContentUri("external"), docMimes),
        )
    }
}

/**
 * Formatters are expensive to create (the Persian ones load ICU calendar data), and
 * file lists ask for a size and a date per row while scrolling, so they are cached
 * per thread: java.text formats are not thread-safe.
 */
private val formatters = ThreadLocal.withInitial { mutableMapOf<String, java.text.Format>() }

private fun cached(key: String, make: () -> java.text.Format): java.text.Format =
    formatters.get()!!.getOrPut(key, make)

/** A medium date ("12 Dey 1404" in Persian) without building a formatter per row. */
fun dateMedium(locale: java.util.Locale, time: Long): String =
    (cached("date:$locale") { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale) }
        as java.text.DateFormat).format(java.util.Date(time))

/** An integer in the locale's digits, cached like [dateMedium]. */
fun intText(locale: java.util.Locale, value: Long): String =
    (cached("int:$locale") { java.text.NumberFormat.getIntegerInstance(locale) }
        as java.text.NumberFormat).format(value)

/**
 * A size for display, in the app locale: Persian digits and decimal separator when the
 * locale is fa (NumberFormat follows Locale.getDefault, which the per-app language sets).
 * Unit symbols stay KB/MB/GB/TB.
 */
fun humanSize(bytes: Long): String {
    val locale = java.util.Locale.getDefault()
    if (bytes < 1024) return "${intText(locale, bytes)} B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = bytes / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    val digits = if (v < 10) 1 else 0
    val number = (cached("num:$locale:$digits") {
        java.text.NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = digits
            maximumFractionDigits = digits
            // "1000 KB", not "1,000 KB": the value is already scaled to its unit.
            isGroupingUsed = false
        }
    } as java.text.NumberFormat).format(v)
    return "$number ${units[i]}"
}
