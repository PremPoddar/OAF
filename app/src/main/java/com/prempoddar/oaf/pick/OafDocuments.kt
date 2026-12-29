package com.prempoddar.oaf.pick

import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.AppLocale
import com.prempoddar.oaf.ui.browser.Storage
import java.io.File
import java.io.FileNotFoundException

/**
 * OAF in Android's own file picker ("Open from"), for apps that open documents through it rather
 * than asking an app: the phone's storage and SD cards, browsable, searchable and editable by the
 * app that asked, as Acode and other file apps offer. Needs "All files access".
 */
class OafDocuments : DocumentsProvider() {
    private val rootColumns = arrayOf(
        Root.COLUMN_ROOT_ID, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY,
        Root.COLUMN_DOCUMENT_ID, Root.COLUMN_AVAILABLE_BYTES, Root.COLUMN_MIME_TYPES,
    )
    private val docColumns = arrayOf(
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE,
    )

    override fun onCreate() = true

    /** A user-facing message in the app's language (the provider's context follows the system). */
    private fun message(res: Int, arg: String): String =
        context?.let { AppLocale.wrap(it).getString(res, arg) } ?: arg

    private fun roots() = runCatching { Storage.roots(context!!) }.getOrDefault(emptyList())

    /** True for a storage root itself: it may be browsed, never deleted or renamed. */
    private fun isRoot(f: File): Boolean = roots().any { it.dir.canonicalPath == f.canonicalPath }

    /** Adds only the columns the caller asked for; MatrixCursor throws on the rest. */
    private fun row(c: MatrixCursor, values: Map<String, Any?>) {
        val r = c.newRow()
        for ((name, value) in values) if (c.getColumnIndex(name) >= 0) r.add(name, value)
    }

    /**
     * One "OAF" in the list. With an SD card it opens on a choice of Phone and SD card; with
     * only the phone's storage it opens straight into it.
     */
    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: rootColumns)
        if (!Storage.hasAllFilesAccess()) return c
        val all = roots()
        if (all.isEmpty()) return c
        val free = all.sumOf { it.dir.freeSpace }
        row(c, mapOf(
            Root.COLUMN_ROOT_ID to "oaf",
            Root.COLUMN_FLAGS to (Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_LOCAL_ONLY),
            Root.COLUMN_ICON to R.mipmap.ic_launcher,
            Root.COLUMN_TITLE to "OAF",
            Root.COLUMN_SUMMARY to message(R.string.sys_documents_free_space, com.prempoddar.oaf.ui.browser.humanSize(free)),
            Root.COLUMN_DOCUMENT_ID to if (all.size == 1) all.first().dir.absolutePath else TOP,
            Root.COLUMN_AVAILABLE_BYTES to free,
            Root.COLUMN_MIME_TYPES to "*/*",
        ))
        return c
    }

    /** Document ids are absolute paths, kept inside the storage roots; [TOP] lists the roots. */
    private fun fileFor(id: String): File {
        if (id == TOP) throw FileNotFoundException("not a file")
        val f = File(id)
        val real = f.canonicalPath
        if (roots().none { r -> real == r.dir.canonicalPath || real.startsWith(r.dir.canonicalPath + "/") }) throw FileNotFoundException(id)
        // The path as named, not canonicalised, so a symlink is itself for rename/delete.
        return f
    }

    private fun mimeOf(f: File) = if (f.isDirectory) Document.MIME_TYPE_DIR
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"

    private fun addRow(c: MatrixCursor, f: File) {
        var flags = 0
        if (f.canWrite()) {
            if (!isRoot(f)) flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
            flags = flags or if (f.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        }
        val mime = mimeOf(f)
        if (mime.startsWith("image/") || mime.startsWith("video/")) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        row(c, mapOf(
            Document.COLUMN_DOCUMENT_ID to f.absolutePath,
            Document.COLUMN_MIME_TYPE to mime,
            Document.COLUMN_DISPLAY_NAME to f.name.ifEmpty { f.absolutePath },
            Document.COLUMN_LAST_MODIFIED to f.lastModified(),
            Document.COLUMN_FLAGS to flags,
            Document.COLUMN_SIZE to if (f.isFile) f.length() else null,
        ))
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: docColumns)
        if (documentId == TOP) row(c, mapOf(
            Document.COLUMN_DOCUMENT_ID to TOP, Document.COLUMN_MIME_TYPE to Document.MIME_TYPE_DIR,
            Document.COLUMN_DISPLAY_NAME to "OAF", Document.COLUMN_FLAGS to 0,
        )) else addRow(c, fileFor(documentId))
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: docColumns)
        if (parentDocumentId == TOP) {
            // The phone's storage and each card, by their names rather than their folder names.
            roots().forEach { r ->
                addRow(c, r.dir)
            }
            return relabel(c, roots().associate { r -> r.dir.absolutePath to (r.labelRes?.let { res -> context?.let { AppLocale.wrap(it).getString(res) } } ?: r.label) })
        }
        fileFor(parentDocumentId).listFiles()?.filter { !it.name.startsWith(".") }?.forEach { addRow(c, it) }
        return c
    }

    override fun querySearchDocuments(rootId: String, query: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: docColumns)
        var found = 0
        var visited = 0
        // Walk by hand so the caps stop the walk itself, not just the reporting:
        // searching must never scan the whole storage for a common word.
        val stack = ArrayDeque<File>()
        roots().forEach { stack.addLast(it.dir) }
        while (stack.isNotEmpty() && found < 200 && visited < 20_000) {
            val dir = stack.removeLast()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (found >= 200 || visited >= 20_000) break
                visited++
                if (child.name.startsWith(".") || child.name == "Android") continue
                if (child.name.contains(query, ignoreCase = true)) { addRow(c, child); found++ }
                if (child.isDirectory) stack.addLast(child)
            }
        }
        return c
    }

    /** [c] with storage folders shown as "Phone" and "SD card" instead of "0" and a card id. */
    private fun relabel(c: MatrixCursor, labels: Map<String, String>): Cursor {
        val out = MatrixCursor(c.columnNames)
        val idCol = c.getColumnIndex(Document.COLUMN_DOCUMENT_ID); val nameCol = c.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
        c.moveToPosition(-1)
        while (c.moveToNext()) {
            out.addRow(Array<Any?>(c.columnCount) { i ->
                when {
                    i == nameCol && idCol >= 0 -> labels[c.getString(idCol)] ?: c.getString(i)
                    c.getType(i) == Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    c.getType(i) == Cursor.FIELD_TYPE_NULL -> null
                    else -> c.getString(i)
                }
            })
        }
        return out
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(documentId), ParcelFileDescriptor.parseMode(mode))

    override fun openDocumentThumbnail(documentId: String, sizeHint: Point, signal: CancellationSignal?): android.content.res.AssetFileDescriptor {
        val f = fileFor(documentId)
        val size = android.util.Size(sizeHint.x.coerceIn(64, 1024), sizeHint.y.coerceIn(64, 1024))
        val bmp = (if (mimeOf(f).startsWith("video/")) android.media.ThumbnailUtils.createVideoThumbnail(f, size, signal)
        else android.media.ThumbnailUtils.createImageThumbnail(f, size, signal))
            ?: throw FileNotFoundException(f.name)
        val dir = File(context!!.cacheDir, "doc-thumbs").apply { mkdirs() }
        // Keep the thumbnail cache bounded: drop the oldest past a few hundred.
        runCatching {
            val old = dir.listFiles()?.sortedBy { it.lastModified() }.orEmpty()
            if (old.size > 300) old.take(old.size - 300).forEach { it.delete() }
        }
        val out = File(dir, "${f.path.hashCode().toUInt()}-${f.length()}-${f.lastModified()}.jpg")
        val tmp = File(dir, out.name + ".part-" + System.nanoTime())
        try {
            tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
            if (!tmp.renameTo(out)) { out.delete(); if (!tmp.renameTo(out)) throw FileNotFoundException(f.name) }
        } finally { tmp.delete() }
        return android.content.res.AssetFileDescriptor(ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY), 0, android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = runCatching {
        if (parentDocumentId == TOP) documentId != TOP && runCatching { fileFor(documentId) }.isSuccess
        else fileFor(documentId).canonicalPath.startsWith(fileFor(parentDocumentId).canonicalPath + "/")
    }.getOrDefault(false)

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val dir = fileFor(parentDocumentId)
        val clean = displayName.replace('/', '_').replace('\\', '_').trim().takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "_" 
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
        val wanted = if (mimeType != Document.MIME_TYPE_DIR && ext != null && !clean.endsWith(".$ext", true)) "$clean.$ext" else clean
        val f = com.prempoddar.oaf.files.FileOps.freeName(dir, wanted)
        val ok = if (mimeType == Document.MIME_TYPE_DIR) f.mkdir() else f.createNewFile()
        if (!ok) throw FileNotFoundException(message(R.string.sys_documents_couldnt_create, wanted))
        return f.absolutePath
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val f = fileFor(documentId)
        if (isRoot(f)) throw FileNotFoundException(message(R.string.sys_documents_couldnt_rename, f.name))
        val clean = displayName.replace('/', '_').replace('\\', '_').trim()
        if (clean.isEmpty() || clean == "." || clean == "..") throw FileNotFoundException(message(R.string.sys_documents_couldnt_rename, f.name))
        val target = File(f.parentFile, clean)
        if (target.exists() || !f.renameTo(target)) throw FileNotFoundException(message(R.string.sys_documents_couldnt_rename, f.name))
        return target.absolutePath
    }

    override fun deleteDocument(documentId: String) {
        val f = fileFor(documentId)
        if (isRoot(f)) throw FileNotFoundException(message(R.string.sys_documents_couldnt_delete, f.name))
        // A symlink is removed itself, never the contents it points at.
        val ok = if (java.nio.file.Files.isSymbolicLink(f.toPath())) f.delete() else f.deleteRecursively()
        if (!ok && f.exists()) throw FileNotFoundException(message(R.string.sys_documents_couldnt_delete, f.name))
    }

    override fun getDocumentType(documentId: String): String = if (documentId == TOP) Document.MIME_TYPE_DIR else mimeOf(fileFor(documentId))

    private companion object { const val TOP = "oaf:top" }
}
