package com.prempoddar.oaf.files

import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.ui.browser.kindOf
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Finds files by what's written inside them: text and code, Word, Excel and PowerPoint (and their
 * OpenDocument cousins), and PDFs. Each match comes with a snippet of the words around it.
 */
object ContentSearch {
    data class Hit(val file: File, val snippet: String)

    private const val MAX_BYTES = 25L * 1024 * 1024
    private const val MAX_TEXT = 2_000_000
    private const val PDF_PAGES = 40

    /** Text already read, so typing one more letter doesn't read every file again. */
    private val cache = object : android.util.LruCache<String, String>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: String) = value.length
    }

    /** Up to [limit] matches for [query] under [dir], nearest folders first. [onHit] is called as
     *  each match is found, so the screen can show results while the search is still going. */
    suspend fun search(dir: File, query: String, showHidden: Boolean, limit: Int = 200, maxFiles: Int = 4_000, onHit: ((Hit) -> Unit)? = null): List<Hit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val hits = ArrayList<Hit>()
        var looked = 0
        // One engine for every PDF, rather than starting one per file.
        val pdf = runCatching { io.github.artcraftandroid.pdfcraft.core.MobileSession() }.getOrNull()
        try {
            for (f in dir.walkTopDown().onEnter { showHidden || !it.name.startsWith(".") || it == dir }.maxDepth(12)) {
                coroutineContext.ensureActive()
                if (!f.isFile || f.length() > MAX_BYTES || (!showHidden && f.name.startsWith("."))) continue
                val text = textCached(f, pdf) ?: continue
                if (++looked > maxFiles) break
                snippet(text, q)?.let { hit -> hits += Hit(f, hit); onHit?.invoke(Hit(f, hit)) }
                if (hits.size >= limit) break
            }
        } finally {
            pdf?.let { runCatching { it.close() } }
        }
        return hits
    }

    /** [f]'s words, from the cache when it hasn't changed since they were read. */
    private fun textCached(f: File, pdf: io.github.artcraftandroid.pdfcraft.core.MobileSession?): String? {
        val key = "${f.path}:${f.lastModified()}:${f.length()}"
        cache.get(key)?.let { return it }
        val text = runCatching { textOf(f, pdf) }.getOrNull() ?: return null
        cache.put(key, text)
        return text
    }

    /** The searchable words in [f], or null for files with no text to search. */
    fun textOf(f: File): String? = textOf(f, null)

    private fun textOf(f: File, pdf: io.github.artcraftandroid.pdfcraft.core.MobileSession?): String? = when (kindOf(f)) {
        FileKind.TEXT, FileKind.CODE, FileKind.MARKDOWN, FileKind.CSV, FileKind.TSV, FileKind.JSON, FileKind.XML, FileKind.YAML -> readText(f)
        FileKind.HTML, FileKind.SVG -> readText(f)?.let(::stripTags)
        FileKind.DOCX -> zipText(f) { it == "word/document.xml" || it.startsWith("word/header") || it.startsWith("word/footer") }
        FileKind.XLSX -> zipText(f) { it == "xl/sharedStrings.xml" || it.startsWith("xl/worksheets/") }
        FileKind.PPTX -> zipText(f) { it.startsWith("ppt/slides/slide") || it.startsWith("ppt/notesSlides/") }
        FileKind.ODT, FileKind.ODS, FileKind.ODP -> zipText(f) { it == "content.xml" }
        FileKind.EPUB -> zipText(f) { it.endsWith(".xhtml") || it.endsWith(".html") }
        FileKind.PDF -> pdfText(f, pdf)
        else -> null
    }

    private fun readText(f: File): String? = f.inputStream().use { input ->
        val buf = ByteArray(minOf(f.length(), MAX_TEXT.toLong()).toInt())
        var n = 0
        while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
        // Binary files that slipped through (a .txt that isn't) have NULs; skip them.
        if (buf.take(n.coerceAtMost(1024)).any { it == 0.toByte() }) null else String(buf, 0, n, Charsets.UTF_8)
    }

    private fun zipText(f: File, wanted: (String) -> Boolean): String = ZipFile(f).use { zip ->
        buildString {
            zip.entries().asSequence().filter { !it.isDirectory && wanted(it.name) }.forEach { e ->
                if (length < MAX_TEXT) append(stripTags(zip.getInputStream(e).bufferedReader().readText())).append('\n')
            }
        }
    }

    private fun pdfText(f: File, shared: io.github.artcraftandroid.pdfcraft.core.MobileSession?): String {
        val engine = shared ?: io.github.artcraftandroid.pdfcraft.core.MobileSession()
        try {
            val doc = runCatching { engine.open(f.absolutePath, null) }.getOrNull() ?: return ""
            return try {
                (0 until minOf(doc.pages.size, PDF_PAGES)).joinToString("\n") { p -> engine.pagePlainText(doc.id, p.toUInt()) }
            } catch (e: Exception) {
                ""
            } finally {
                runCatching { engine.close(doc.id, true) }
            }
        } finally {
            if (shared == null) runCatching { engine.close() }
        }
    }

    /** Markup out, entities decoded, and a space where tags were so words don't run together. */
    fun stripTags(xml: String): String = xml
        .replace(Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
        .replace(Regex("</(w:p|a:p|text:p|p|div|br|tr|li|h[1-6])>|<br\\s*/?>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")
        .replace(Regex("[ \t]+"), " ")

    /** The words around the first match, or null if [query] isn't in [text]. */
    fun snippet(text: String, query: String): String? {
        val at = text.indexOf(query, ignoreCase = true)
        if (at < 0) return null
        val start = maxOf(0, at - 40); val end = minOf(text.length, at + query.length + 60)
        val piece = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
        return (if (start > 0) "…" else "") + piece + (if (end < text.length) "…" else "")
    }
}
