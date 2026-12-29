package io.github.artcraftandroid.pdfcraft.engine

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.text
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Where the app keeps the files it works on. The engine reads and writes real paths, so a
 * document opened from another app (a `content://` URI) is copied into the app's files first, and
 * saving writes the result back to that URI when the app may write there.
 */
class DocumentFiles(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Working copies of opened documents, one folder per source. */
    private val workDir = File(context.filesDir, "Documents").apply { mkdirs() }

    /** Files handed to other apps (share, print), through the FileProvider. */
    private val shareDir = File(context.cacheDir, "share").apply {
        mkdirs()
        // copies handed out by an earlier run: the receiving app has had its chance by now
        val settled = System.currentTimeMillis() - 60 * 60 * 1000L
        listFiles()?.forEach { if (it.lastModified() < settled) it.deleteRecursively() }
    }

    /** Files the app creates itself (combine, create, scans) before the user saves them somewhere. */
    val createdDir = File(context.filesDir, "Created").apply { mkdirs() }

    /** The working copy of [uri]: copied in (again) unless it is a file the app already owns. */
    fun workingCopy(uri: Uri): File {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val f = File(requireNotNull(uri.path) { context.getString(R.string.files_error_no_path) })
            if (f.canonicalPath.startsWith(context.filesDir.canonicalPath)) return f
        }
        val name = displayName(uri)
        val dir = File(workDir, sha(uri.toString())).apply { mkdirs() }
        val target = File(dir, name)
        // A working copy newer than its source holds edits the source doesn't have (a save that
        // couldn't write back): copying the source over it again would destroy them.
        val sourceModified = lastModified(uri)
        if (target.isFile && target.length() > 0 && sourceModified != null && target.lastModified() > sourceModified + 1000) return target
        val tmp = File(dir, ".$name.${System.nanoTime()}.part")
        try {
            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { context.getString(R.string.common_file_unreadable) }
                tmp.outputStream().use { input.copyTo(it) }
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true)
            }
        } finally {
            tmp.delete()
        }
        // the copy keeps the source's date, which the More sheet shows as when it was modified
        lastModified(uri)?.let { target.setLastModified(it) }
        return target
    }

    /** When [uri] was last modified (ms), when its provider says: a document's or a media file's date. */
    fun lastModified(uri: Uri): Long? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return uri.path?.let { File(it).lastModified() }?.takeIf { it > 0 }
        fun column(name: String): Long? = runCatching {
            resolver.query(uri, arrayOf(name), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        }.getOrNull()
        return column(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.takeIf { it > 0 }
            ?: column(MediaStore.MediaColumns.DATE_MODIFIED)?.takeIf { it > 0 }?.times(1000)
    }

    /**
     * Throw away the working copy of [uri], its document closed, when the app keeps access to
     * [uri]: it is copied in again the next time it opens. A file another app lent for one visit
     * keeps its copy, which is what Recent opens once Android takes that access back.
     */
    fun dropCopyIfReachable(uri: Uri) {
        if (!readableAgain(uri.toString(), readGrants())) return
        File(workDir, sha(uri.toString())).deleteRecursively()
    }

    /** The places the app was given lasting read access to: documents, and folders (On device). */
    private fun readGrants(): List<String> = resolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }

    /**
     * Whether the app can open [uri] again later: a file it can read, a document it was given
     * lasting access to, or one inside a folder it was given (a document link built on that
     * folder's: `…/tree/<folder>/document/<file>`).
     */
    private fun readableAgain(uri: String, grants: List<String>): Boolean = when {
        uri.startsWith("file:") -> Uri.parse(uri).path?.let { File(it).canRead() } == true
        uri.startsWith("content:") -> grants.any { g -> uri == g || uri.startsWith("$g/document/") }
        else -> false
    }

    /**
     * Remove the working copies no longer needed: those of documents that left [recent], and of
     * those in it whose original the app can read again. The [open] document's copy stays, and so
     * does one written in the last few minutes (a document being opened right now).
     */
    fun pruneCopies(recent: Collection<String>, open: String?) {
        val grants = readGrants()
        val wanted = recent.filter { !readableAgain(it, grants) }.mapTo(HashSet()) { sha(it) }
        open?.let { wanted += sha(it) }
        val settled = System.currentTimeMillis() - 10 * 60 * 1000L
        workDir.listFiles()?.forEach { dir ->
            if (dir.name !in wanted && dir.lastModified() < settled) dir.deleteRecursively()
        }
    }

    /** The working copy made earlier for [uri], if there is one (for thumbnails). */
    fun existingCopy(uri: Uri): File? =
        File(workDir, sha(uri.toString())).listFiles()?.firstOrNull { it.isFile && !it.name.startsWith(".") }

    /** The file name another app gives [uri], ending in `.pdf`. */
    fun displayName(uri: Uri): String {
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: text(R.string.files_default_document_pdf_name)
        return safeName(name)
    }

    /** The file name another app gives [uri], as it is (any extension). */
    fun displayNameRaw(uri: Uri): String {
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: text(R.string.files_default_file_name)
        return capName(name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().ifEmpty { text(R.string.files_default_file_name) })
    }

    /** The size of [uri] in bytes, when its provider says. */
    fun size(uri: Uri): Long? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return uri.path?.let { File(it).length() }
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        }.getOrNull()
    }

    /** Whether the app may write to [uri] (a document the user picked with write access). */
    fun canWrite(uri: Uri): Boolean {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return uri.path?.let { File(it).canWrite() } == true
        // a provider that says its document can't be written refuses whatever access the picker
        // granted (Android's media documents, which the picker's Recent shows: "Media is read-only")
        if (DocumentsContract.isDocumentUri(context, uri) && documentFlags(uri)?.let { it and DocumentsContract.Document.FLAG_SUPPORTS_WRITE == 0 } == true) return false
        val granted = resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return granted || runCatching { resolver.openFileDescriptor(uri, "wa")?.close(); true }.getOrDefault(false)
    }

    /** A document's flags (DocumentsContract.Document.FLAG_*), when its provider says. */
    private fun documentFlags(uri: Uri): Int? = runCatching {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) else null }
    }.getOrNull()

    /**
     * Write [file] over [uri]. A plain file is replaced by rename, so a failure midway leaves
     * the old file whole. A document URI can only be truncated and rewritten, so its current
     * contents are kept aside first and put back if the write fails.
     */
    fun writeBack(file: File, uri: Uri) {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val target = File(requireNotNull(uri.path) { context.getString(R.string.files_error_no_path) })
            if (target.canonicalPath != file.canonicalPath) copyAtomically(file, target)
            return
        }
        val backupDir = File(context.filesDir, "writeback-backup").apply { mkdirs() }
        val backup = File(backupDir, sha(uri.toString()) + ".bak")
        val backedUp = runCatching {
            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { context.getString(R.string.common_file_unreadable) }
                val tmp = File(backupDir, backup.name + ".part")
                tmp.outputStream().use { input.copyTo(it) }
                if (!tmp.renameTo(backup)) { backup.delete(); tmp.renameTo(backup) }
            }
            backup.isFile
        }.getOrDefault(false)
        try {
            val out = resolver.openOutputStream(uri, "wt") ?: error(context.getString(R.string.files_error_write))
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
        } catch (e: Exception) {
            if (backedUp) runCatching {
                resolver.openOutputStream(uri, "wt")?.use { o -> backup.inputStream().use { it.copyTo(o) } }
            }
            throw e
        } finally {
            if (backedUp) backup.delete()
        }
    }

    /** Copy [source] over [target] by way of a neighbour file and a rename: [target] is never half-written. */
    fun copyAtomically(source: File, target: File) {
        if (source.canonicalPath == target.canonicalPath) return
        val dir = target.absoluteFile.parentFile ?: error(context.getString(R.string.files_error_no_path))
        dir.mkdirs()
        val tmp = File(dir, ".${target.name}.${System.nanoTime()}.part")
        try {
            source.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) error(context.getString(R.string.files_error_write))
            }
        } finally {
            tmp.delete()
        }
    }

    /** Keep access to [uri] across restarts, for Recent files (when the provider allows it). */
    fun keepAccess(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .recoverCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** A copy of [file] under [name] that other apps may read, and its URI. */
    fun shareable(file: File, name: String = file.name): Uri = shareableAll(listOf(file to safeName(name))).first()

    /**
     * Copies of [files] that other apps may read (a document, pictures of pages), each under its
     * own name, and their URIs. The last ones handed out are cleared first. When the copies can't
     * be made (a full phone has no room for them), the error says so in words.
     */
    fun shareableAll(files: List<Pair<File, String>>): List<Uri> {
        shareDir.listFiles()?.forEach { it.deleteRecursively() }
        val dir = File(shareDir, System.nanoTime().toString())
        try {
            if (!dir.mkdirs()) throw IOException("can't make $dir")
            return files.map { (file, name) ->
                val copy = File(dir, capName(name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").ifBlank { file.name }))
                file.copyTo(copy, overwrite = true)
                FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
            }
        } catch (e: IOException) {
            dir.deleteRecursively()
            val full = shareDir.usableSpace < files.sumOf { it.first.length() } + 1024 * 1024
            throw IOException(context.getString(if (full) R.string.files_error_share_no_space else R.string.files_error_share), e)
        }
    }

    /** A new file in the app's own space for a document it makes, named [name] (made unique). */
    fun newCreated(name: String): File {
        val base = safeName(name).removeSuffix(".pdf")
        var f = File(createdDir, "$base.pdf")
        var n = 1
        while (f.exists()) f = File(createdDir, "$base (${n++}).pdf")
        return f
    }

    /**
     * Save [file] into the phone's Downloads as [name] (made unique by the system if taken) and
     * return its URI; no storage permission is needed for the app's own downloads.
     */
    fun saveToDownloads(file: File, name: String, mime: String = "application/pdf"): Uri {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, capName(name))
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: error(context.getString(R.string.files_error_save_downloads))
        try {
            resolver.openOutputStream(uri).use { out ->
                requireNotNull(out) { context.getString(R.string.files_error_save_downloads) }
                file.inputStream().use { it.copyTo(out) }
            }
            resolver.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /**
     * Save [file] as [name] in folder [tree], one the app has lasting access to (the folder for
     * scans, #60); its link. The folder's provider may change the name if it's taken.
     */
    fun saveToFolder(tree: Uri, file: File, name: String, mime: String = "application/pdf"): Uri {
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        val uri = requireNotNull(android.provider.DocumentsContract.createDocument(resolver, parent, mime, capName(name))) { context.getString(R.string.files_error_write) }
        try {
            resolver.openOutputStream(uri, "w").use { out ->
                requireNotNull(out) { context.getString(R.string.files_error_write) }
                file.inputStream().use { it.copyTo(out) }
            }
        } catch (e: Exception) {
            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
        return uri
    }

    /** Save an image into Pictures/PdfCraft (exported pages). */
    fun saveToPictures(file: File, name: String, mime: String): Uri {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, capName(name))
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/PdfCraft")
        }
        val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error(context.getString(R.string.files_error_save_image))
        try {
            resolver.openOutputStream(uri).use { out ->
                requireNotNull(out) { context.getString(R.string.files_error_save_image) }
                file.inputStream().use { it.copyTo(out) }
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    /** Where [uri] is, as a person would say it: a folder path, or the app that provided it. */
    fun displayLocation(uri: Uri): String = when (uri.scheme) {
        ContentResolver.SCHEME_FILE -> uri.path?.substringBeforeLast('/')?.replace("/storage/emulated/0", context.getString(R.string.files_location_internal_storage)) ?: context.getString(R.string.files_location_this_device)
        else -> {
            val auth = uri.authority.orEmpty()
            when {
                auth.contains("downloads") -> context.getString(R.string.files_location_downloads)
                auth.contains("externalstorage") -> context.getString(R.string.files_location_internal_storage) + (Uri.decode(uri.lastPathSegment ?: "").substringAfter(':', "").substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "/$it" })
                auth.contains("media") -> context.getString(R.string.files_location_media)
                else -> context.packageManager.resolveContentProvider(auth, 0)?.loadLabel(context.packageManager)?.toString() ?: context.getString(R.string.files_location_another_app)
            }
        }
    }

    companion object {
        /** A file name without path separators or control characters, ending in `.pdf`. */
        fun safeName(name: String): String {
            val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').ifEmpty { text(R.string.files_default_document_name) }
            return capName(if (clean.lowercase().endsWith(".pdf")) clean else "$clean.pdf")
        }

        /**
         * [name] short enough for the filesystem, extension kept. The limit is 255 bytes,
         * and Persian letters take two bytes each, so a long Persian title (plus a suffix
         * like " (2)" or ".part" added later) ran past it and the save was refused. Capped
         * at 200 bytes, cut between characters, never inside one.
         */
        fun capName(name: String): String {
            if (name.toByteArray(Charsets.UTF_8).size <= 200) return name
            val dot = name.lastIndexOf('.')
            val ext = if (dot > 0 && name.length - dot <= 10) name.substring(dot) else ""
            val budget = 200 - ext.toByteArray(Charsets.UTF_8).size
            val base = name.removeSuffix(ext)
            val out = StringBuilder()
            var bytes = 0
            var i = 0
            while (i < base.length) {
                val cp = Character.codePointAt(base, i)
                val size = when {
                    cp < 0x80 -> 1
                    cp < 0x800 -> 2
                    cp < 0x10000 -> 3
                    else -> 4
                }
                if (bytes + size > budget) break
                out.appendCodePoint(cp)
                bytes += size
                i += Character.charCount(cp)
            }
            return out.toString().trimEnd().trimEnd('.').ifEmpty { text(R.string.files_default_document_name) } + ext
        }

        private fun sha(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(12).joinToString("") { "%02x".format(java.util.Locale.US, it) }
    }
}
