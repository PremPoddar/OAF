package com.prempoddar.oaf.files

import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.ui.browser.kindOf
import io.github.artcraftandroid.pdfcraft.core.MobileSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
    /** Reading a file is mostly waiting on the disk or the PDF engine, so a few workers help. */
    private const val WORKERS = 3

    /** Text already read, so typing one more letter doesn't read every file again. */
    private val cache = object : android.util.LruCache<String, String>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: String) = value.length
    }

    /** Up to [limit] matches for [query] under [dir], nearest folders first. [onHit] is called as
     *  each match is found and [onProgress] with how many files were looked at so far (and the
     *  total to look at), so the screen can show results and progress while the search runs.
     *  Both callbacks run on worker threads; cancelling the caller stops the search. */
    suspend fun search(
        dir: File, query: String, showHidden: Boolean, limit: Int = 200, maxFiles: Int = 4_000,
        onHit: ((Hit) -> Unit)? = null,
        onProgress: ((looked: Int, total: Int) -> Unit)? = null,
    ): List<Hit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val candidates = withContext(Dispatchers.IO) {
            dir.walkTopDown().onEnter { showHidden || !it.name.startsWith(".") || it == dir }.maxDepth(12)
                .filter { it.isFile && it.length() <= MAX_BYTES && (showHidden || !it.name.startsWith(".")) }
                // Bounded candidate list: never materialise a whole storage walk.
                .take(minOf(maxFiles.coerceAtLeast(1) * 4, 20_000))
                .toList()
        }
        val total = candidates.size
        onProgress?.invoke(0, total)
        if (total == 0) return emptyList()
        val hits = ArrayList<Hit>()
        val lock = Mutex()
        val looked = AtomicInteger(0)
        val done = AtomicInteger(0)
        val progressOrder = Any()
        val stop = AtomicBoolean(false)
        val files = Channel<File>(64)
        var producer: Job? = null

        fun stopAll() {
            if (stop.compareAndSet(false, true)) {
                // Cancelling the producer runs its finally, which closes the channel and wakes
                // any worker still waiting for a file.
                producer?.cancel()
            }
        }

        coroutineScope<Unit> {
            val workers: List<Job> = List(WORKERS) {
                launch(Dispatchers.IO) {
                    val pdf = LazyPdf()
                    try {
                        for (f in files) {
                            coroutineContext.ensureActive()
                            if (stop.get()) break
                            try {
                                val text = textCached(f, pdf)
                                if (text != null) {
                                    if (looked.incrementAndGet() > maxFiles) { stopAll(); break }
                                    val snippet = snippet(text, q)
                                    if (snippet != null) {
                                        var full = false
                                        lock.withLock {
                                            if (hits.size < limit) {
                                                val hit = Hit(f, snippet)
                                                hits += hit
                                                onHit?.invoke(hit)
                                                full = hits.size >= limit
                                            }
                                        }
                                        if (full) { stopAll(); break }
                                    }
                                }
                            } finally {
                                synchronized(progressOrder) {
                                    val n = done.incrementAndGet().coerceAtMost(total)
                                    onProgress?.invoke(n, total)
                                }
                            }
                        }
                    } finally {
                        pdf.close()
                    }
                }
            }
            producer = launch(Dispatchers.IO) {
                try {
                    for (f in candidates) {
                        coroutineContext.ensureActive()
                        if (stop.get()) break
                        files.send(f)
                    }
                } finally {
                    files.close()
                }
            }
            producer?.join()
            workers.forEach { it.join() }
        }
        return hits.sortedWith(compareBy({ it.file.path.count { c -> c == File.separatorChar } }, { it.file.path }))
    }

    /** One engine per worker, started only when that worker meets a PDF. */
    private class LazyPdf {
        private var session: MobileSession? = null
        private var tried = false

        fun get(): MobileSession? {
            if (!tried) {
                tried = true
                session = runCatching { MobileSession() }.getOrNull()
            }
            return session
        }

        fun close() {
            session?.let { runCatching { it.close() } }
            session = null
        }
    }

    /** [f]'s words, from the cache when it hasn't changed since they were read. */
    private fun textCached(f: File, pdf: LazyPdf): String? {
        val key = "${f.path}:${f.lastModified()}:${f.length()}"
        cache.get(key)?.let { return it }
        val text = runCatching { textOf(f, pdf) }.getOrNull() ?: return null
        cache.put(key, text)
        return text
    }

    /** The searchable words in [f], or null for files with no text to search. */
    fun textOf(f: File): String? = textOf(f, null)

    private fun textOf(f: File, pdf: LazyPdf?): String? = when (kindOf(f)) {
        FileKind.TEXT, FileKind.CODE, FileKind.MARKDOWN, FileKind.CSV, FileKind.TSV, FileKind.JSON, FileKind.XML, FileKind.YAML -> readText(f)
        FileKind.HTML, FileKind.SVG -> readText(f)?.let(::stripTags)
        FileKind.DOCX -> zipText(f) { it == "word/document.xml" || it.startsWith("word/header") || it.startsWith("word/footer") }
        FileKind.XLSX -> zipText(f) { it == "xl/sharedStrings.xml" || it.startsWith("xl/worksheets/") }
        FileKind.PPTX -> zipText(f) { it.startsWith("ppt/slides/slide") || it.startsWith("ppt/notesSlides/") }
        FileKind.ODT, FileKind.ODS, FileKind.ODP -> zipText(f) { it == "content.xml" }
        FileKind.EPUB -> zipText(f) { it.endsWith(".xhtml") || it.endsWith(".html") }
        FileKind.PDF -> pdfText(f, pdf?.get())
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
            // Cap before reading: each entry is read only up to the remaining
            // budget, so a zip bomb entry is never held whole in memory.
            zip.entries().asSequence().filter { !it.isDirectory && wanted(it.name) }.take(200).forEach { e ->
                val budget = MAX_TEXT - length
                if (budget <= 0) return@forEach
                val bytes = zip.getInputStream(e).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (out.size() < budget) {
                        val n = input.read(buf, 0, minOf(buf.size, budget - out.size()))
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                append(stripTags(String(bytes, Charsets.UTF_8))).append('\n')
            }
        }
    }

    private fun pdfText(f: File, shared: MobileSession?): String {
        val engine = shared ?: MobileSession()
        try {
            val doc = runCatching { engine.open(f.absolutePath, null) }.getOrNull() ?: return ""
            return try {
                (0 until minOf(doc.pages.size, PDF_PAGES)).joinToString("\n") { p -> engine.pagePlainText(doc.id, p.toUInt()) }
                    .take(MAX_TEXT)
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
