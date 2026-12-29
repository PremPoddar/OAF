package com.prempoddar.oaf.pdf

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.text.format.Formatter
import com.prempoddar.oaf.R
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.io.DocSource
import io.github.artcraftandroid.pdfcraft.PdfCompression
import io.github.artcraftandroid.pdfcraft.core.DocumentInfo
import io.github.artcraftandroid.pdfcraft.core.MobileException
import io.github.artcraftandroid.pdfcraft.core.MobileSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** The PDF tools that work on a file the user picks, without opening a viewer. */
enum class PdfTool { Compress, Protect, Unprotect, Combine, Split, Watermark, Flatten }

/** What the tool needs: a compression level or target, passwords, the watermark's text. */
data class PdfToolOptions(
    val level: Int = 1,
    val targetBytes: Long? = null,
    /** The password that opens the file. */
    val password: String? = null,
    /** The permissions (owner) password of an encrypted file. */
    val ownerPassword: String? = null,
    /** One password per file, for Combine. */
    val passwords: List<String?> = emptyList(),
    val newPassword: String? = null,
    val watermark: String? = null,
)

/** What the tool did. */
sealed interface PdfToolResult {
    /** The files it wrote. */
    data class Saved(val files: List<File>) : PdfToolResult

    /** A file needs a password: its index, whether the last try was wrong, and whether it is the
     *  permissions password (the owner one). */
    data class PasswordNeeded(val index: Int, val wrong: Boolean, val owner: Boolean = false) : PdfToolResult

    /** It could not be done; [message] says why. */
    data class Failed(val message: String) : PdfToolResult
}

/** Runs one PDF tool over picked files and writes the result to Downloads/OAF PDF. */
object PdfToolRunner {
    /** Where the results go. */
    fun outputDir(context: Context): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OAF PDF").apply { mkdirs() }

    /** [outputDir] checked writable; without all-files access the raw write error that
     *  followed said nothing useful, so name the actual problem instead. */
    private fun requireOutputDir(context: Context): File {
        val dir = outputDir(context)
        if (!dir.isDirectory || !dir.canWrite()) throw IOException(context.getString(R.string.sys_pdf_no_access_downloads))
        return dir
    }

    /** Saves [doc] via a cache temp file, so a failed save never leaves a partial result. */
    private fun saveDoc(context: Context, session: MobileSession, doc: Long, toolKind: PdfTool, sourceName: String): File {
        val tmp = File.createTempFile("pdftool-out", ".pdf", context.cacheDir)
        try {
            tool(session, "doc_save", mapOf("doc" to doc, "path" to tmp.absolutePath, "full" to true))
            val out = FileOps.freeName(requireOutputDir(context), outputName(toolKind, sourceName))
            try {
                tmp.copyTo(out, overwrite = false)
            } catch (t: Throwable) {
                out.delete()
                throw t
            }
            return out
        } finally {
            tmp.delete()
        }
    }

    /** The name the tool's result gets, from the file it came from. */
    fun outputName(tool: PdfTool, source: String): String {
        val stem = source.substringBeforeLast('.', source)
        val suffix = when (tool) {
            PdfTool.Compress -> "_compressed"
            PdfTool.Protect -> "_protected"
            PdfTool.Unprotect -> "_unlocked"
            PdfTool.Watermark -> "_watermarked"
            PdfTool.Flatten -> "_flattened"
            PdfTool.Split -> "_pages"
            PdfTool.Combine -> "_combined"
        }
        return "$stem$suffix.pdf"
    }

    /** [validate] in the app's language. */
    fun validate(context: Context, tool: PdfTool, options: PdfToolOptions, sourceBytes: Long): String? = when (tool) {
        PdfTool.Protect -> {
            val pw = options.newPassword
            if (pw == null || pw.length !in 6..128 || pw.any { it < '!' || it > '~' }) context.getString(R.string.sys_pdf_password_rule)
            else null
        }
        PdfTool.Compress -> if (options.targetBytes != null && !PdfCompression.validTarget(options.targetBytes, sourceBytes)) context.getString(R.string.sys_pdf_size_rule)
        else null
        PdfTool.Watermark -> if (options.watermark.isNullOrBlank()) context.getString(R.string.sys_pdf_watermark_text_required) else null
        else -> null
    }

    /** Why the tool cannot run with these options, or null when it can. */
    fun validate(tool: PdfTool, options: PdfToolOptions, sourceBytes: Long): String? = when (tool) {
        PdfTool.Protect -> {
            val pw = options.newPassword
            if (pw == null || pw.length !in 6..128 || pw.any { it < '!' || it > '~' }) "Use a password of 6 to 128 printable characters."
            else null
        }
        PdfTool.Compress -> if (options.targetBytes != null && !PdfCompression.validTarget(options.targetBytes, sourceBytes)) "Choose a size between 10 KB and the file's size."
        else null
        PdfTool.Watermark -> if (options.watermark.isNullOrBlank()) "Type the watermark's text." else null
        else -> null
    }

    /** Runs [tool] over [uris] and returns what it did. */
    suspend fun run(context: Context, tool: PdfTool, uris: List<Uri>, options: PdfToolOptions): PdfToolResult {
        if (uris.isEmpty()) return PdfToolResult.Failed(context.getString(R.string.sys_pdf_no_file_chosen))
        val session = MobileSession()
        val cache = File(context.cacheDir, "pdftool-${System.nanoTime()}").apply { mkdirs() }
        try {
            val files = uris.map { copyIn(context, it, cache) }
            return when (tool) {
                PdfTool.Compress -> compress(context, session, files, options)
                PdfTool.Protect -> protect(context, session, files, options)
                PdfTool.Unprotect -> unprotect(context, session, files, options)
                PdfTool.Combine -> combine(context, session, files, options)
                PdfTool.Split -> split(context, session, files, options)
                PdfTool.Watermark -> watermark(context, session, files, options)
                PdfTool.Flatten -> flatten(context, session, files, options)
            }
        } catch (e: PasswordAsk) {
            return PdfToolResult.PasswordNeeded(e.index, e.wrong)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return PdfToolResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.sys_pdf_couldnt_change))
        } finally {
            runCatching { session.close() }
            cache.deleteRecursively()
        }
    }

    /** A file that needs a password to go on. */
    private class PasswordAsk(val index: Int, val wrong: Boolean) : RuntimeException()

    /** The size each preset would make, by optimizing the file for real. Empty when it cannot be
     *  measured, for example when it needs a password. [onSize] is called as each level finishes. */
    suspend fun measure(context: Context, uri: Uri, onSize: (Int, Long) -> Unit = { _, _ -> }): Map<Int, Long> {
        val session = MobileSession()
        val cache = File(context.cacheDir, "pdfmeasure-${System.nanoTime()}").apply { mkdirs() }
        try {
            val source = copyIn(context, uri, cache)
            coroutineContext.ensureActive()
            val info = session.open(source.absolutePath, null)
            val doc = info.id
            try {
                val sizes = linkedMapOf<Int, Long>()
                for (level in 0..2) {
                    coroutineContext.ensureActive()
                    val tmp = File(cache, "m$level-${System.nanoTime()}.pdf")
                    optimize(session, doc.toLong(), tmp, PdfCompression.preset(level))
                    if (tmp.exists()) {
                        val size = tmp.length()
                        sizes[level] = size
                        onSize(level, size)
                    }
                    tmp.delete()
                }
                return sizes
            } finally {
                runCatching { session.close(doc, true) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyMap()
        } finally {
            runCatching { session.close() }
            cache.deleteRecursively()
        }
    }

    /** A copy of the picked file in the cache, under its own name. */
    private fun copyIn(context: Context, uri: Uri, dir: File): File {
        val name = DocSource.fromUri(context, uri).name.replace(Regex("[\\/:*?\"<>|]"), "_").ifBlank { "file.pdf" }
        val out = FileOps.freeName(dir, name)
        context.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } }
            ?: throw IOException(context.getString(R.string.sys_pdf_couldnt_read))
        return out
    }

    /** Opens a file, turning a password failure into a question for the user. */
    private fun openWith(session: MobileSession, path: String, password: String?, index: Int): DocumentInfo = try {
        session.open(path, password)
    } catch (e: MobileException.NeedsPassword) {
        throw PasswordAsk(index, wrong = false)
    } catch (e: MobileException.WrongPassword) {
        throw PasswordAsk(index, wrong = true)
    }

    private fun tool(session: MobileSession, name: String, args: Map<String, Any?>): JSONObject =
        JSONObject(session.execute(name, toJson(args).toString()))

    /** Writes an optimized copy of [doc] to [out] with [settings]. */
    private fun optimize(session: MobileSession, doc: Long, out: File, settings: PdfCompression.Settings) {
        val images = mapOf(
            "downsample" to true, "ppi" to settings.ppi, "above_ppi" to settings.abovePpi,
            "compression" to "jpeg", "quality" to settings.quality,
        )
        tool(session, "doc_optimize", mapOf(
            "doc" to doc, "path" to out.absolutePath, "color" to images, "gray" to images,
            "discard_thumbnails" to true, "remove_unreferenced_dests" to true,
        ))
    }

    private suspend fun compress(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        val source = files.first()
        val info = openWith(session, source.absolutePath, options.password, 0)
        val doc = info.id
        try {
            val target = options.targetBytes
            val settings = if (target != null) PdfCompression.attempts() else listOf(PdfCompression.preset(options.level))
            var smallest = Long.MAX_VALUE
            for (s in settings) {
                coroutineContext.ensureActive()
                val tmp = File(context.cacheDir, "compress-${System.nanoTime()}.pdf")
                try {
                optimize(session, doc.toLong(), tmp, s)
                if (!tmp.exists()) {
                    tmp.delete()
                    continue
                }
                val size = tmp.length()
                if (size < smallest) smallest = size
                if (target == null && size >= source.length()) {
                    tmp.delete()
                    return PdfToolResult.Failed(context.getString(R.string.sys_pdf_already_smallest))
                }
                if (target == null || size <= target) {
                    val out = FileOps.freeName(requireOutputDir(context), outputName(PdfTool.Compress, source.name))
                    try {
                        tmp.copyTo(out, overwrite = false)
                    } catch (t: Throwable) {
                        out.delete()
                        throw t
                    }
                    return PdfToolResult.Saved(listOf(out))
                }
                } finally {
                    tmp.delete()
                }
            }
            return PdfToolResult.Failed(
                if (smallest == Long.MAX_VALUE) context.getString(R.string.sys_pdf_couldnt_make_small_unknown)
                else context.getString(R.string.sys_pdf_couldnt_make_small, Formatter.formatShortFileSize(context, smallest)),
            )
        } finally {
            runCatching { session.close(doc, true) }
        }
    }

    private suspend fun protect(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        val source = files.first()
        val info = openWith(session, source.absolutePath, options.password, 0)
        if (info.encrypted) return PdfToolResult.Failed(context.getString(R.string.sys_pdf_already_has_password))
        val doc = info.id
        try {
            tool(session, "doc_protect", mapOf("doc" to doc.toLong(), "open_password" to options.newPassword))
            return PdfToolResult.Saved(listOf(saveDoc(context, session, doc.toLong(), PdfTool.Protect, source.name)))
        } finally {
            runCatching { session.close(doc, true) }
        }
    }

    private suspend fun unprotect(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        val source = files.first()
        val info = openWith(session, source.absolutePath, options.ownerPassword ?: options.password, 0)
        if (!info.encrypted) return PdfToolResult.Failed(context.getString(R.string.sys_pdf_no_password))
        val doc = info.id
        try {
            try {
                tool(session, "doc_unprotect", mapOf("doc" to doc.toLong()))
            } catch (e: Exception) {
                // the document was opened with its open password: only the permissions one may change security
                if (e.message?.contains("owner password", ignoreCase = true) == true)
                    return PdfToolResult.PasswordNeeded(0, wrong = options.ownerPassword != null, owner = true)
                throw e
            }
            return PdfToolResult.Saved(listOf(saveDoc(context, session, doc.toLong(), PdfTool.Unprotect, source.name)))
        } finally {
            runCatching { session.close(doc, true) }
        }
    }

    private suspend fun combine(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        if (files.size < 2) return PdfToolResult.Failed(context.getString(R.string.sys_pdf_choose_two))
        for ((index, file) in files.withIndex()) {
            coroutineContext.ensureActive()
            val check = tool(session, "doc_combine_check", mapOf("path" to file.absolutePath, "password" to options.passwords.getOrNull(index)))
            when (check.optString("problem")) {
                "password" -> return PdfToolResult.PasswordNeeded(index, wrong = false)
                "wrong_password" -> return PdfToolResult.PasswordNeeded(index, wrong = true)
                "not_permitted" -> return PdfToolResult.PasswordNeeded(index, wrong = false, owner = true)
                "unreadable" -> return PdfToolResult.Failed(context.getString(R.string.sys_pdf_file_couldnt_read, file.name))
            }
        }
        val tmp = File.createTempFile("pdftool-combine", ".pdf", context.cacheDir)
        try {
            coroutineContext.ensureActive()
            tool(session, "doc_combine", mapOf(
                "paths" to files.map { it.absolutePath },
                "passwords" to files.indices.map { options.passwords.getOrNull(it) },
                "out" to tmp.absolutePath,
            ))
            val out = FileOps.freeName(requireOutputDir(context), outputName(PdfTool.Combine, files.first().name))
            try {
                tmp.copyTo(out, overwrite = false)
            } catch (t: Throwable) {
                out.delete()
                throw t
            }
            return PdfToolResult.Saved(listOf(out))
        } finally {
            tmp.delete()
        }
    }

    private suspend fun split(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        val source = files.first()
        val info = openWith(session, source.absolutePath, options.password, 0)
        val doc = info.id
        try {
            val staging = File(context.cacheDir, "pdfsplit-${System.nanoTime()}").apply { mkdirs() }
            try {
                coroutineContext.ensureActive()
                tool(session, "doc_split", mapOf("doc" to doc.toLong(), "every" to 1, "out_dir" to staging.absolutePath))
                val staged = staging.listFiles()?.filter { it.isFile && it.name.endsWith(".pdf") }.orEmpty().sortedBy { it.name }
                if (staged.isEmpty()) return PdfToolResult.Failed(context.getString(R.string.sys_pdf_couldnt_split))
                // A fresh folder each time: re-splitting a shorter file must not leave
                // (or report) stale pages from the previous split.
                val dir = FileOps.freeName(requireOutputDir(context), source.name.substringBeforeLast('.', source.name) + "_pages")
                dir.mkdirs()
                try {
                    val parts = staged.map { part ->
                        coroutineContext.ensureActive()
                        File(dir, part.name).also { part.copyTo(it, overwrite = false) }
                    }
                    return PdfToolResult.Saved(parts)
                } catch (t: Throwable) {
                    dir.deleteRecursively()
                    throw t
                }
            } finally {
                staging.deleteRecursively()
            }
        } finally {
            runCatching { session.close(doc, true) }
        }
    }

    private suspend fun watermark(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        val source = files.first()
        val info = openWith(session, source.absolutePath, options.password, 0)
        val doc = info.id
        try {
            tool(session, "doc_watermark", mapOf("doc" to doc.toLong(), "text" to options.watermark))
            return PdfToolResult.Saved(listOf(saveDoc(context, session, doc.toLong(), PdfTool.Watermark, source.name)))
        } finally {
            runCatching { session.close(doc, true) }
        }
    }

    private suspend fun flatten(context: Context, session: MobileSession, files: List<File>, options: PdfToolOptions): PdfToolResult {
        val source = files.first()
        val info = openWith(session, source.absolutePath, options.password, 0)
        val doc = info.id
        try {
            tool(session, "doc_flatten", mapOf("doc" to doc.toLong(), "comments" to true, "fields" to true))
            return PdfToolResult.Saved(listOf(saveDoc(context, session, doc.toLong(), PdfTool.Flatten, source.name)))
        } finally {
            runCatching { session.close(doc, true) }
        }
    }
}
