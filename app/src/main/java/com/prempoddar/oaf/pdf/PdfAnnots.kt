package com.prempoddar.oaf.pdf

import io.github.artcraftandroid.pdfcraft.core.CommentInfo
import io.github.artcraftandroid.pdfcraft.core.LinkInfo
import org.json.JSONArray
import org.json.JSONObject

/** An annotation as the viewer needs it: where it is, what it says, and where a link goes. */
class PdfAnnot(
    val index: Int,
    val subtype: String,
    val box: Box,
    val contents: String?,
    val color: Int?,
    val uri: String?,
    val page: Int?,
) {
    val isLink get() = subtype == "Link"
    /** Notes, markup, drawings and shapes: what the annotate tools made or can remove. */
    val isMarkup get() = subtype in setOf("Text", "Highlight", "Underline", "StrikeOut", "Squiggly", "Ink", "Square", "Circle", "Line", "FreeText", "Polygon", "PolyLine", "Stamp", "Caret")
}

object PdfAnnots {
    enum class Markup(val kind: String) {
        HIGHLIGHT("highlight"), UNDERLINE("underline"), STRIKEOUT("strikeout"), SQUIGGLY("squiggly")
    }

    enum class Shape { RECTANGLE, ELLIPSE, LINE, ARROW }

    /** Every comment and link on page [pageIndex] (0-based), as [PdfAnnot]. */
    fun list(session: PdfSession, pageIndex: Int): List<PdfAnnot> {
        val info = session.document()
        val w = info.pages.getOrNull(pageIndex)?.width ?: 1f
        val h = info.pages.getOrNull(pageIndex)?.height ?: 1f
        val out = ArrayList<PdfAnnot>()
        for (c in session.engine.comments(session.doc)) {
            if (c.page.toInt() != pageIndex) continue
            out += PdfAnnot(
                c.index.toInt(),
                c.subtype,
                PageGeom.boxOf(c.rect, w, h),
                c.contents,
                c.color?.toInt(),
                null,
                null,
            )
        }
        for (l in session.engine.links(session.doc, pageIndex.toUInt())) {
            out += PdfAnnot(
                out.size,
                "Link",
                PageGeom.boxOf(l.rect, w, h),
                null,
                null,
                l.uri,
                l.page?.toInt(),
            )
        }
        return out
    }

    private fun colour(rgb: Int) = "#%06X".format(rgb and 0xFFFFFF)

    /** Highlight, underline, strike out or squiggle the text under [lines] (one box per line of text). */
    fun markup(session: PdfSession, pageIndex: Int, kind: Markup, lines: List<Box>, rgb: Int, note: String? = null) {
        if (lines.isEmpty()) return
        val info = session.document().pages.getOrNull(pageIndex) ?: return
        val args = linkedMapOf<String, Any?>(
            "type" to kind.kind,
            "quads" to lines.map { PageGeom.rect(it, info.width, info.height).let { r ->
                // The engine's quads are 8 numbers per line, user-space corners top-left, top-right,
                // bottom-left, bottom-right; we give it the display rect and let it map.
                listOf(r[0], r[1], r[2], r[1], r[0], r[3], r[2], r[3])
            } },
            "color" to colour(rgb),
        )
        note?.let { args["contents"] = it }
        session.mutate("comment_add", mapOf("doc" to session.doc.toLong(), "page" to pageIndex + 1) + args)
    }

    /** Freehand drawing; each stroke is a list of display points. */
    fun ink(session: PdfSession, pageIndex: Int, strokes: List<List<Pair<Float, Float>>>, rgb: Int, widthPt: Float, opacity: Float = 1f) {
        val info = session.document().pages.getOrNull(pageIndex) ?: return
        val paths = strokes.filter { it.isNotEmpty() }.map { s -> s.map { (x, y) -> listOf(x * info.width, y * info.height) } }
        if (paths.isEmpty()) return
        session.mutate("comment_add", mapOf(
            "doc" to session.doc.toLong(),
            "page" to pageIndex + 1,
            "type" to "ink",
            "strokes" to paths,
            "color" to colour(rgb),
            "width" to widthPt,
            "opacity" to opacity,
        ))
    }

    /** A sticky note at a display point. */
    fun note(session: PdfSession, pageIndex: Int, x: Float, y: Float, text: String, rgb: Int = 0xF5C518) {
        val info = session.document().pages.getOrNull(pageIndex) ?: return
        session.mutate("comment_add", mapOf(
            "doc" to session.doc.toLong(),
            "page" to pageIndex + 1,
            "type" to "note",
            "at" to listOf(x * info.width, y * info.height),
            "contents" to text,
            "color" to colour(rgb),
        ))
    }

    /** A rectangle, ellipse, line or arrow from [a] to [b] (display points). */
    fun shape(session: PdfSession, pageIndex: Int, kind: Shape, a: Pair<Float, Float>, b: Pair<Float, Float>, rgb: Int, widthPt: Float) {
        val info = session.document().pages.getOrNull(pageIndex) ?: return
        val base = mapOf(
            "doc" to session.doc.toLong(),
            "page" to pageIndex + 1,
            "color" to colour(rgb),
            "width" to widthPt,
        )
        when (kind) {
            Shape.RECTANGLE -> session.mutate("comment_add", base + mapOf(
                "type" to "rectangle",
                "rect" to PageGeom.rect(Box.of(a.first, a.second, b.first, b.second), info.width, info.height),
            ))
            Shape.ELLIPSE -> session.mutate("comment_add", base + mapOf(
                "type" to "oval",
                "rect" to PageGeom.rect(Box.of(a.first, a.second, b.first, b.second), info.width, info.height),
            ))
            Shape.LINE -> session.mutate("comment_add", base + mapOf(
                "type" to "line",
                "from" to listOf(a.first * info.width, a.second * info.height),
                "to" to listOf(b.first * info.width, b.second * info.height),
            ))
            Shape.ARROW -> session.mutate("comment_add", base + mapOf(
                "type" to "arrow",
                "from" to listOf(a.first * info.width, a.second * info.height),
                "to" to listOf(b.first * info.width, b.second * info.height),
            ))
        }
    }

    fun setContents(session: PdfSession, pageIndex: Int, index: Int, text: String) {
        session.mutate("comment_edit", mapOf(
            "doc" to session.doc.toLong(),
            "page" to pageIndex + 1,
            "index" to index + 1,
            "contents" to text,
        ))
    }

    fun delete(session: PdfSession, pageIndex: Int, index: Int) {
        session.mutate("comment_delete", mapOf(
            "doc" to session.doc.toLong(),
            "page" to pageIndex + 1,
            "index" to index + 1,
        ))
    }
}