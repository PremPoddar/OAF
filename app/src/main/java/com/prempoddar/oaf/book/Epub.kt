package com.prempoddar.oaf.book

import com.prempoddar.oaf.R
import com.prempoddar.oaf.archive.Archives
import com.prempoddar.oaf.data.SysText
import com.prempoddar.oaf.xml.Xml
import com.prempoddar.oaf.xml.descendants
import com.prempoddar.oaf.xml.kids
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile

/** A book unpacked to [root]: chapters in reading order and its table of contents. */
class EpubBook(val title: String, val author: String?, val root: File, val chapters: List<Chapter>, val toc: List<TocItem>) {
    /** [file] is the chapter on disk; [title] comes from the table of contents when it names it. */
    class Chapter(val file: File, val title: String?)
    class TocItem(val title: String, val chapter: Int, val fragment: String?, val level: Int)

    fun chapterOf(file: File): Int = chapters.indexOfFirst { it.file.canonicalPath == file.canonicalPath }
}

object Epub {
    fun open(epub: File, dir: File): EpubBook {
        unpack(epub, dir)
        val root = dir.canonicalFile
        fun contained(from: File, href: String): File? {
            val path = decode(href.substringBefore('#'))
            if (path.isBlank()) return null
            // An absolute href would ignore [from]; anchor it at the book root instead.
            val candidate = if (path.startsWith("/")) File(root, path.substring(1)) else File(from, path)
            val canonical = candidate.canonicalFile
            return canonical.takeIf { it.path == root.path || it.path.startsWith(root.path + File.separator) }
        }
        fun readCapped(f: File) = f.inputStream().use { Xml.readCapped(it) }
        val containerFile = File(root, "META-INF/container.xml")
        val container = Xml.parse(if (containerFile.exists()) readCapped(containerFile) else error(SysText.get(R.string.sys_not_epub_container, "Not an EPUB (no container)")))
        val opfPath = container.documentElement.descendants("rootfile").firstOrNull()?.getAttribute("full-path")?.takeIf { it.isNotBlank() }
            ?: error(SysText.get(R.string.sys_not_epub_package, "Not an EPUB (no package)"))
        val opfFile = contained(root, opfPath)?.takeIf { it.isFile }
            ?: error(SysText.get(R.string.sys_not_epub_package, "Not an EPUB (no package)"))
        val opf = Xml.parse(readCapped(opfFile)).documentElement
        val base = opfFile.parentFile ?: root
        val meta = opf.descendants("metadata").firstOrNull()
        val title = meta?.descendants("title")?.firstOrNull()?.textContent?.trim()?.ifEmpty { null } ?: epub.nameWithoutExtension
        val author = meta?.descendants("creator")?.firstOrNull()?.textContent?.trim()?.ifEmpty { null }

        class Item(val id: String, val href: String, val type: String, val props: String)
        val manifest = opf.descendants("item").map { Item(it.getAttribute("id"), it.getAttribute("href"), it.getAttribute("media-type"), it.getAttribute("properties")) }
        val byId = manifest.associateBy { it.id }
        fun fileOf(href: String, from: File = base) = contained(from, href)
        val spine = opf.descendants("itemref").filter { it.getAttribute("linear") != "no" }.mapNotNull { byId[it.getAttribute("idref")] }
            .filter { it.type.contains("html") || it.type.contains("xml") }.mapNotNull { fileOf(it.href) }.filter { it.isFile }

        // Table of contents: EPUB 3 navigation document, else the EPUB 2 NCX.
        val tocEntries = ArrayList<Triple<String, String, Int>>() // title, href relative to base dir of the toc file, level
        var tocDir = base
        val nav = manifest.firstOrNull { it.props.split(' ').contains("nav") }
        if (nav != null) runCatching {
            val navFile = fileOf(nav.href) ?: return@runCatching
            tocDir = navFile.parentFile ?: base
            val doc = Xml.parse(readCapped(navFile)).documentElement
            val tocNav = doc.descendants("nav").firstOrNull { n -> n.attributes.let { a -> (0 until a.length).any { a.item(it).nodeName.endsWith("type") && a.item(it).nodeValue == "toc" } } }
                ?: doc.descendants("nav").firstOrNull()
            fun walk(ol: Element, level: Int) {
                if (level > 50 || tocEntries.size > 10_000) return
                ol.kids("li").forEach { li ->
                    val a = li.kids().firstOrNull { it.localName == "a" || it.localName == "span" }
                    val href = a?.getAttribute("href").orEmpty()
                    if (a != null && href.isNotEmpty()) tocEntries += Triple(a.textContent.trim().replace(Regex("\\s+"), " "), href, level)
                    li.kids("ol").forEach { walk(it, level + 1) }
                }
            }
            tocNav?.kids("ol")?.forEach { walk(it, 0) }
        }
        if (tocEntries.isEmpty()) {
            val ncxItem = opf.descendants("spine").firstOrNull()?.getAttribute("toc")?.let { byId[it] } ?: manifest.firstOrNull { it.type == "application/x-dtbncx+xml" }
            if (ncxItem != null) runCatching {
                val ncxFile = fileOf(ncxItem.href) ?: return@runCatching
                tocDir = ncxFile.parentFile ?: base
                val doc = Xml.parse(readCapped(ncxFile)).documentElement
                fun walk(parent: Element, level: Int) {
                    if (level > 50 || tocEntries.size > 10_000) return
                    parent.kids("navPoint").forEach { np ->
                        val label = np.descendants("text").firstOrNull()?.textContent?.trim().orEmpty()
                        val src = np.kids("content").firstOrNull()?.getAttribute("src").orEmpty()
                        if (src.isNotEmpty()) tocEntries += Triple(label, src, level)
                        walk(np, level + 1)
                    }
                }
                doc.descendants("navMap").firstOrNull()?.let { walk(it, 0) }
            }
        }
        val toc = tocEntries.mapNotNull { (t, href, level) ->
            val f = fileOf(href, tocDir) ?: return@mapNotNull null
            val i = spine.indexOfFirst { it.path == f.path }
            if (i < 0) null else EpubBook.TocItem(t.ifEmpty { "Chapter ${i + 1}" }, i, href.substringAfter('#', "").ifEmpty { null }, level)
        }
        val chapters = spine.mapIndexed { i, f -> EpubBook.Chapter(f, toc.firstOrNull { it.chapter == i && it.fragment == null }?.title ?: toc.firstOrNull { it.chapter == i }?.title) }
        if (chapters.isEmpty()) error(SysText.get(R.string.sys_epub_no_chapters, "This EPUB has no readable chapters"))
        return EpubBook(title, author, dir, chapters, toc)
    }

    /** Unpacks once per book: a marker remembers which file the folder holds. */
    private fun unpack(epub: File, dir: File) {
        val marker = File(dir, ".oaf-${epub.length()}-${epub.lastModified()}")
        if (marker.exists()) return
        dir.deleteRecursively()
        dir.mkdirs()
        val root = dir.canonicalFile
        var total = 0L
        var count = 0
        ZipFile(epub).use { zip ->
            for (e in zip.entries()) {
                if (e.isDirectory) continue
                if (++count > 10_000) Xml.tooLarge()
                val path = Archives.clean(e.name) ?: continue
                val target = File(root, path)
                if (!target.canonicalPath.startsWith(root.path + File.separator)) continue
                target.parentFile?.mkdirs()
                zip.getInputStream(e).use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var entryTotal = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            entryTotal += n; total += n
                            if (entryTotal > Xml.MAX_PART_BYTES || total > Xml.MAX_TOTAL_BYTES) Xml.tooLarge()
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
        }
        marker.createNewFile()
    }

    /** Percent-decoding for hrefs; a stray % or + stays as it is (URLDecoder would crash or eat +). */
    private fun decode(s: String): String {
        if (!s.contains('%')) return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val hex = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { bytes.write(hex); i += 3 } else { bytes.write(s[i].toString().toByteArray(Charsets.UTF_8)); i++ }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}
