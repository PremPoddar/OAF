package com.prempoddar.oaf.io

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.prempoddar.oaf.R
import com.prempoddar.oaf.format.Detector
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.format.Lang
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * A file OAF has been asked to open, whether from its own browser (a real path) or from another
 * app (a content URI). Viewers read it through here; editors save through here.
 */
class DocSource(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String?,
    /** Set when OAF can reach the real file (its own browser, or file:// URIs). */
    val file: File?,
) {
    var kind: FileKind = FileKind.UNKNOWN
        private set
    var lang: Lang = Lang.PLAIN
        private set

    fun open(context: Context): InputStream {
        file?.let { return it.inputStream() }
        // A bare file:// path from another app is never opened with OAF's own
        // access; only paths vetted in [fromUri] become [file].
        if (uri.scheme == ContentResolver.SCHEME_FILE) error(context.getString(R.string.sys_cant_open_named, name))
        return context.contentResolver.openInputStream(uri) ?: error(context.getString(R.string.sys_cant_open_named, name))
    }

    /** True when saving back to the same file is possible. */
    fun canWrite(context: Context): Boolean = when {
        file != null -> file.canWrite()
        uri.scheme == ContentResolver.SCHEME_CONTENT -> runCatching { context.contentResolver.openFileDescriptor(uri, "rw")?.close(); true }.getOrDefault(false)
        else -> false
    }

    /**
     * Overwrites the original file. For a real file this writes a temp sibling
     * and renames it over the original on close, so a crash mid-save cannot
     * truncate the original. (A content URI's provider still truncates.)
     */
    fun openOutput(context: Context): OutputStream {
        val target = file ?: return context.contentResolver.openOutputStream(uri, "wt")
            ?: error(context.getString(R.string.sys_cant_save_named, name))
        val tmp = File(target.parentFile, target.name + ".oaf-part-" + System.nanoTime())
        val out = tmp.outputStream()
        return object : java.io.FilterOutputStream(out) {
            private var closed = false
            override fun close() {
                if (closed) return
                closed = true
                try {
                    super.close()
                    if (!tmp.renameTo(target)) {
                        // Some filesystems won't rename over; only now drop the old.
                        target.delete()
                        if (!tmp.renameTo(target)) error(context.getString(R.string.sys_cant_save_named, name))
                    }
                } finally { tmp.delete() }
            }
        }
    }

    /** A real file to read from: the file itself, or a copy in the cache for content URIs. */
    fun local(context: Context): File {
        file?.let { return it }
        val dir = File(context.cacheDir, "open").apply { mkdirs() }
        // Strong hash + size in the name: no hashCode collisions, and a changed
        // file (different size) gets a fresh copy instead of a stale one.
        val copy = File(dir, "${sha256(uri.toString()).take(32)}-$size-${name.filter { it.isLetterOrDigit() || it == '.' }.takeLast(60)}")
        synchronized(localLock) {
            if (!copy.exists()) {
                val tmp = File(dir, copy.name + ".part-" + System.nanoTime())
                try {
                    open(context).use { i -> tmp.outputStream().use { i.copyTo(it) } }
                    if (!tmp.renameTo(copy) && !copy.exists()) error(context.getString(R.string.sys_cant_open_named, name))
                } finally { tmp.delete() }
                prune(dir, keep = copy)
            }
        }
        return copy
    }

    /** A video or audio link another app asked OAF to play; it streams and is never read here. */
    val isStream get() = uri.scheme == "http" || uri.scheme == "https"

    fun detect(context: Context): DocSource {
        if (isStream) {
            val m = mime.orEmpty().lowercase()
            kind = when {
                m.startsWith("audio/") -> FileKind.AUDIO
                m.startsWith("video/") || "mpegurl" in m || "dash" in m -> FileKind.VIDEO
                else -> Detector.detect(name, mime, ByteArray(0)).kind.takeIf { it == FileKind.AUDIO || it == FileKind.VIDEO } ?: FileKind.VIDEO
            }
            return this
        }
        val head = runCatching { open(context).use { s -> s.readNBytesCompat(8192) } }.getOrDefault(ByteArray(0))
        val r = Detector.detect(name, mime, head, zipEntries = { zipEntries(context) }, zipText = { zipText(context, it) })
        kind = r.kind
        lang = r.lang
        return this
    }

    private fun zipEntries(context: Context): List<String> = if (file != null) {
        ZipFile(file).use { z -> z.entries().asSequence().map { it.name }.toList() }
    } else {
        ZipInputStream(open(context)).use { zis -> generateSequence { zis.nextEntry }.map { it.name }.take(5_000).toList() }
    }

    private fun zipText(context: Context, entry: String): String? = runCatching {
        ZipInputStream(open(context)).use { zis ->
            generateSequence { zis.nextEntry }.firstOrNull { it.name == entry }?.let { zis.readNBytesCompat(512).decodeToString() }
        }
    }.getOrNull()

    companion object {
        private val localLock = Any()

        internal fun sha256(s: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
                .joinToString("") { "%02x".format(java.util.Locale.US, it) }

        /** Drops old cache copies (over a week, or past the newest 50), keeping [keep]. */
        internal fun prune(dir: File, keep: File? = null) {
            runCatching {
                val cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
                val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
                files.forEachIndexed { i, f ->
                    if (f != keep && (i >= 50 || f.lastModified() < cutoff)) f.delete()
                }
            }
        }

        /** Received copies older than 90 days go, so they don't pile up forever. */
        private fun pruneReceived(base: File) {
            runCatching {
                val cutoff = System.currentTimeMillis() - 90L * 24 * 3600 * 1000
                base.listFiles()?.filter { d ->
                    d.isDirectory && (d.listFiles()?.maxOfOrNull { it.lastModified() } ?: d.lastModified()) < cutoff
                }?.forEach { it.deleteRecursively() }
            }
        }

        /**
         * Paths another app may ask OAF to open directly: shared storage and
         * OAF's own folders. Anything else (another app's private data, system
         * paths) is refused, so OAF can't be used as a confused deputy.
         */
        private fun allowedPath(context: Context, f: File): Boolean {
            val real = runCatching { f.canonicalPath }.getOrNull() ?: return false
            val roots = listOfNotNull(
                android.os.Environment.getExternalStorageDirectory(),
                File("/storage"),
                context.filesDir, context.cacheDir,
                context.getExternalFilesDir(null), context.externalCacheDir,
            )
            return roots.any { r ->
                val rp = runCatching { r.canonicalPath }.getOrNull() ?: return@any false
                real == rp || real.startsWith(rp + File.separator)
            }
        }

        fun fromFile(f: File) = DocSource(Uri.fromFile(f), f.name, f.length(), null, f)

        /**
         * A file handed over by another app. Its permission to read usually ends when that app
         * says so, so unless it can be kept for good (and saved back to), OAF keeps its own copy
         * in a private folder: Recents can then open it again later. Run off the main thread.
         */
        fun received(context: Context, uri: Uri, mimeHint: String?): DocSource {
            val original = fromUri(context, uri, mimeHint)
            // Already a real file: either it came that way, or a Downloads "msf:" document was
            // resolved to the file behind it.
            if (original.uri.scheme != ContentResolver.SCHEME_CONTENT) return original
            val kept = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            }.getOrDefault(false)
            if (kept) return original
            return runCatching {
                val base = File(context.filesDir, "received").apply { mkdirs() }
                pruneReceived(base)
                val dir = File(base, sha256(uri.toString()).take(32)).apply { mkdirs() }
                val safe = original.name.replace(Regex("[\\/:*?\"<>|]"), "_").ifBlank { context.getString(R.string.sys_fallback_file_name) }
                var copy = File(dir, safe)
                synchronized(localLock) {
                    if (copy.exists() && original.size >= 0 && copy.length() != original.size) {
                        // A different file under the same name: keep both, so edits
                        // to the earlier copy are never overwritten by re-receiving.
                        copy = com.prempoddar.oaf.files.FileOps.freeName(dir, safe)
                    }
                    if (!copy.exists()) {
                        val tmp = File(dir, copy.name + ".part-" + System.nanoTime())
                        try {
                            original.open(context).use { i -> tmp.outputStream().use { i.copyTo(it) } }
                            if (!tmp.renameTo(copy) && !copy.exists()) error(original.name)
                        } finally { tmp.delete() }
                    }
                }
                DocSource(Uri.fromFile(copy), original.name, copy.length(), original.mime, copy)
            }.getOrDefault(original)
        }

        fun fromUri(context: Context, uri: Uri, mimeHint: String? = null): DocSource {
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                fileUriFile(uri.path, uri.encodedPath)?.takeIf { allowedPath(context, it) }?.let { return fromFile(it) }
                // Refused path: a source with no file, whose open() will fail.
                val refusedName = uri.lastPathSegment?.substringAfterLast('/') ?: context.getString(R.string.sys_fallback_file_name)
                return DocSource(uri, refusedName, -1, mimeHint, null)
            }
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) documentFile(context, uri)?.let { return fromFile(it) }
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: context.getString(R.string.sys_fallback_file_name)
            var size = -1L
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            }
            return DocSource(uri, name, size, mimeHint ?: context.contentResolver.getType(uri), null)
        }

        /**
         * The real file behind a content URI, when the provider is one of Android's own and the
         * app can reach it: Downloads (the picker's "msf:" and "raw:" ids), external storage
         * ("primary:", "home:" and SD card volumes), and MediaStore. Anything else stays a
         * content URI and is copied when it opens.
         */
        private fun documentFile(context: Context, uri: Uri): File? {
            val id = runCatching { android.provider.DocumentsContract.getDocumentId(uri) }.getOrNull()
            if (id != null && uri.authority == "com.android.providers.downloads.documents" && id.startsWith("msf:")) {
                return mediaFile(context, id.removePrefix("msf:").toLongOrNull())
            }
            if (id != null && (uri.authority == "com.android.providers.downloads.documents" || uri.authority == "com.android.externalstorage.documents")) {
                if (id.startsWith("raw:")) return File(id.removePrefix("raw:")).takeIf { it.canRead() && allowedPath(context, it) }
                val path = documentPath(
                    id,
                    android.os.Environment.getExternalStorageDirectory(),
                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS),
                    File("/storage"),
                )
                if (path != null) return path.takeIf { it.canRead() && allowedPath(context, it) }
                if (uri.authority == "com.android.providers.downloads.documents") {
                    return mediaFile(context, id.toLongOrNull())
                }
            }
            if (uri.authority == "media") return mediaFile(context, uri.lastPathSegment?.toLongOrNull())
            // MediaStore's document provider ids look like "image:80", "video:12", "audio:3".
            if (id != null && (uri.authority?.startsWith("com.android.providers.media") == true)) {
                return mediaFile(context, id.substringAfter(':').toLongOrNull())
            }
            return null
        }

        /** The file MediaStore knows as [id], when it is still there and readable. */
        private fun mediaFile(context: Context, id: Long?): File? {
            id ?: return null
            return runCatching {
                context.contentResolver.query(
                    android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL),
                    arrayOf(android.provider.MediaStore.MediaColumns.DATA),
                    "${android.provider.MediaStore.MediaColumns._ID} = ?", arrayOf(id.toString()), null,
                )?.use { c -> if (c.moveToFirst()) c.getString(0)?.let(::File)?.takeIf { it.canRead() && allowedPath(context, it) } else null }
            }.getOrNull()
        }
    }
}

/** A file URI is normally decoded, but a literal "%20" in its name must not become a missing space-named file. */
internal fun fileUriFile(decodedPath: String?, encodedPath: String?): File? {
    val decoded = decodedPath?.let(::File) ?: return null
    if (decoded.exists()) return decoded
    return encodedPath?.let(::File)?.takeIf { it.exists() } ?: decoded
}

/**
 * The path an external-storage document id names, on Android's shared storage. [primary] is the
 * phone's own storage, [documents] its Documents folder, [storage] where SD cards are mounted.
 */
internal fun documentPath(id: String, primary: File, documents: File, storage: File): File? = when {
    id.startsWith("raw:") -> File(id.removePrefix("raw:"))
    id.startsWith("primary:") -> File(primary, id.removePrefix("primary:"))
    id.startsWith("home:") -> File(documents, id.removePrefix("home:"))
    ':' in id -> File(storage, id.substringBefore(':') + "/" + id.substringAfter(':'))
    else -> null
}

/** Reads up to [n] bytes (InputStream.readNBytes needs Android 13). */
fun InputStream.readNBytesCompat(n: Int): ByteArray {
    val out = ByteArray(n)
    var total = 0
    while (total < n) {
        val r = read(out, total, n - total)
        if (r < 0) break
        total += r
    }
    return out.copyOf(total)
}
