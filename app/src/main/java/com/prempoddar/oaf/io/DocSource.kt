package com.prempoddar.oaf.io

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
    /** True for previews unpacked from an archive: they can be read and copied out, never changed. */
    val readOnly: Boolean = false,
) {
    var kind: FileKind = FileKind.UNKNOWN
        private set
    var lang: Lang = Lang.PLAIN
        private set

    fun open(context: Context): InputStream = file?.inputStream() ?: context.contentResolver.openInputStream(uri) ?: error("Can't open $name")

    /** True when saving back to the same file is possible. */
    fun canWrite(context: Context): Boolean = when {
        readOnly -> false
        file != null -> file.canWrite()
        uri.scheme == ContentResolver.SCHEME_CONTENT -> runCatching { context.contentResolver.openFileDescriptor(uri, "rw")?.close(); true }.getOrDefault(false)
        else -> false
    }

    /** Overwrites the original file. */
    fun openOutput(context: Context): OutputStream {
        if (readOnly) error("$name is read-only")
        return file?.outputStream() ?: context.contentResolver.openOutputStream(uri, "wt") ?: error("Can't save $name")
    }

    /** A real file to read from: the file itself, or a copy in the cache for content URIs. */
    fun local(context: Context): File {
        file?.let { return it }
        val dir = File(context.cacheDir, "open").apply { mkdirs() }
        val copy = File(dir, "${uri.toString().hashCode().toUInt()}-${name.filter { it.isLetterOrDigit() || it == '.' }.takeLast(60)}")
        if (!copy.exists() || copy.length() != size) {
            open(context).use { i -> copy.outputStream().use { i.copyTo(it) } }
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
        fun fromFile(f: File, readOnly: Boolean = false) = DocSource(Uri.fromFile(f), f.name, f.length(), null, f, readOnly)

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
                val dir = File(context.filesDir, "received/${uri.toString().hashCode().toUInt()}").apply { mkdirs() }
                val safe = original.name.replace(Regex("[\\/:*?\"<>|]"), "_").ifBlank { "file" }
                val copy = File(dir, safe)
                original.open(context).use { i -> copy.outputStream().use { i.copyTo(it) } }
                DocSource(Uri.fromFile(copy), original.name, copy.length(), original.mime, copy)
            }.getOrDefault(original)
        }

        fun fromUri(context: Context, uri: Uri, mimeHint: String? = null): DocSource {
            if (uri.scheme == ContentResolver.SCHEME_FILE) fileUriFile(uri.path, uri.encodedPath)?.let { return fromFile(it) }
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) documentFile(context, uri)?.let { return fromFile(it) }
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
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
                if (id.startsWith("raw:")) return File(id.removePrefix("raw:")).takeIf { it.canRead() }
                val path = documentPath(
                    id,
                    android.os.Environment.getExternalStorageDirectory(),
                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS),
                    File("/storage"),
                )
                if (path != null) return path.takeIf { it.canRead() }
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
                )?.use { c -> if (c.moveToFirst()) c.getString(0)?.let(::File)?.takeIf { it.canRead() } else null }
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
