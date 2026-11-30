package com.prempoddar.oaf.pdf

import io.github.artcraftandroid.pdfcraft.core.MobileSession
import io.github.artcraftandroid.pdfcraft.core.TextRange

/** A page's text in reading order, with where each glyph sits. */
class PageText(
    val text: String,
    private val session: MobileSession?,
    private val doc: ULong,
    val page: UInt,
    private val geom: PageSize,
) {
    /** The glyph nearest a point (display 0–1), for starting a selection. */
    fun charAt(x: Float, y: Float): Int? {
        val s = session ?: return null
        return runCatching { s.nearestGlyph(doc, page, x * geom.width, y * geom.height)?.toInt() }.getOrNull()
    }

    /** The word around glyph [i]. */
    fun wordAt(i: Int): IntRange {
        val s = session ?: return i..i
        val rect = runCatching { s.glyphRect(doc, page, i.toUInt()) }.getOrNull().orEmpty()
        if (rect.size < 4) return i..i
        val r = runCatching { s.wordAt(doc, page, (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2, 0f) }.getOrNull()
        val start = r?.start?.toInt() ?: i
        val end = r?.end?.toInt()?.coerceAtLeast(start) ?: start
        return start until end.coerceAtLeast(start + 1)
    }

    /** Boxes covering [range], one per line: what a highlight is drawn from. */
    fun lineBoxes(range: IntRange): List<Box> {
        val s = session ?: return emptyList()
        if (range.last < range.first) return emptyList()
        val rects = runCatching {
            s.textRects(doc, TextRange(page, range.first.toUInt(), (range.last + 1).toUInt()))
        }.getOrDefault(emptyList())
        return rects.chunked(4).map { PageGeom.boxOf(it, geom.width, geom.height) }
    }

    /** Find [query], case-insensitively: glyph ranges of every match. */
    fun find(query: String): List<IntRange> {
        val s = session ?: return emptyList()
        return runCatching {
            s.findInPage(doc, page, query, false, false).map { it.range.start.toInt() until it.range.end.toInt() }
        }.getOrDefault(emptyList())
    }

    /** Text of [range], with spaces and line breaks. */
    fun textOf(range: IntRange): String {
        val s = session ?: return ""
        return runCatching {
            s.textOf(doc, TextRange(page, range.first.toUInt(), (range.last + 1).toUInt()))
        }.getOrDefault("")
    }
}

object PdfText {
    fun page(session: PdfSession, index: Int): PageText {
        val size = session.pages.getOrElse(index) { PageSize(1f, 1f) }
        val text = runCatching { session.engine.pagePlainText(session.doc, index.toUInt()) }.getOrDefault("")
        return PageText(text, session.engine, session.doc, index.toUInt(), size)
    }

    fun empty() = PageText("", null, 0u, 0u, PageSize(1f, 1f))
}
