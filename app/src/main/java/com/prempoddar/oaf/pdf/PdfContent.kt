package com.prempoddar.oaf.pdf

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Something on a page that can be picked: a line of text or a picture. */
class PdfElement internal constructor(
    val kind: Kind,
    /** Paragraph number, added-content index or image number, depending on [source]. */
    internal val ref: Int,
    internal val source: Source,
    val box: Box,
    val text: String = "",
    /** The pieces a tap can land on; one box for everything the engine lists. */
    val parts: List<Box> = listOf(box),
    /** Points, for showing and keeping the text's size when it's edited. */
    val fontSize: Float = 0f,
    /** RGB of the text. */
    val color: Int = 0,
    val fontName: String = "",
) {
    enum class Kind { TEXT, IMAGE, SHAPE, OBJECT }

    internal enum class Source { PARAGRAPH, ADDED_TEXT, ADDED_IMAGE, IMAGE, FORM }
}

/** Fonts offered when text is added; the engine's three standard families. */
enum class FontFamilyChoice { SANS, SERIF, MONO }

object PdfContent {
    /** Everything that can be picked on page [pageIndex] (0-based): text paragraphs, added text, pictures. */
    fun elements(session: PdfSession, pageIndex: Int): List<PdfElement> {
        val info = session.document().pages.getOrNull(pageIndex) ?: return emptyList()
        val (w, h) = info.width to info.height
        val out = ArrayList<PdfElement>()

        val paragraphs = session.execute("text_paragraphs", mapOf("doc" to session.doc.toLong(), "page" to pageIndex + 1))
        paragraphs.optJSONArray("paragraphs")?.objects()?.forEach { p ->
            val text = p.optString("text")
            if (text.isBlank()) return@forEach
            out += PdfElement(
                PdfElement.Kind.TEXT, p.optInt("paragraph"), PdfElement.Source.PARAGRAPH,
                PageGeom.boxOf(p.optJSONArray("rect").floats(), w, h), text,
                fontSize = p.optDouble("size", 0.0).toFloat(),
                color = rgb(p.optString("color")),
                fontName = p.optString("font"),
            )
        }

        val added = session.execute("content_list", mapOf("doc" to session.doc.toLong()))
        added.optJSONArray("items")?.objects()?.forEach { item ->
            if (item.optInt("page") != pageIndex + 1) return@forEach
            val box = PageGeom.boxOf(item.optJSONArray("rect").floats(), w, h)
            val index = item.optInt("index")
            if (item.optString("type") == "text") {
                out += PdfElement(
                    PdfElement.Kind.TEXT, index, PdfElement.Source.ADDED_TEXT, box, item.optString("text"),
                    fontSize = item.optDouble("size", 0.0).toFloat(),
                    fontName = item.optString("font"),
                )
            } else {
                out += PdfElement(PdfElement.Kind.IMAGE, index, PdfElement.Source.ADDED_IMAGE, box)
            }
        }

        val images = session.execute("page_images", mapOf("doc" to session.doc.toLong(), "page" to pageIndex + 1))
        images.optJSONArray("images")?.objects()?.forEach { image ->
            val rect = image.optJSONArray("visible_rect") ?: image.optJSONArray("rect") ?: return@forEach
            val form = image.optString("kind") == "form"
            out += PdfElement(
                if (form) PdfElement.Kind.OBJECT else PdfElement.Kind.IMAGE,
                image.optInt("image"),
                if (form) PdfElement.Source.FORM else PdfElement.Source.IMAGE,
                PageGeom.boxOf(rect.floats(), w, h),
                image.optString("name"),
            )
        }
        return out
    }

    /**
     * Everything under a point, best first: text whose words were touched comes before anything
     * else, then the smallest of the rest (so a cell wins over the page-sized box behind it).
     * Tapping the same spot again steps through this list.
     */
    fun candidates(elements: List<PdfElement>, x: Float, y: Float): List<PdfElement> {
        val slop = 0.004f
        fun touched(e: PdfElement) = e.parts.filter { it.contains(x, y, slop) }
        return elements.filter { touched(it).isNotEmpty() }
            .sortedWith(compareBy<PdfElement>({ if (it.kind == PdfElement.Kind.TEXT) 0 else 1 }, { e -> touched(e).minOf { it.width * it.height } }))
    }

    fun at(elements: List<PdfElement>, x: Float, y: Float): PdfElement? = candidates(elements, x, y).firstOrNull()

    /**
     * What a tap picks when every element is outlined on screen: the boxes under the finger,
     * smallest first (so a logo on a heading, or a word on a background, wins). If the tap just
     * misses everything, the nearest box within a short reach.
     */
    fun pick(elements: List<PdfElement>, x: Float, y: Float): List<PdfElement> {
        val inside = elements.filter { it.box.contains(x, y, 0.006f) }.sortedBy { it.box.width * it.box.height }
        if (inside.isNotEmpty()) return inside
        fun distance(b: Box): Float {
            val dx = maxOf(b.l - x, 0f, x - b.r)
            val dy = maxOf(b.t - y, 0f, y - b.b)
            return kotlin.math.sqrt(dx * dx + dy * dy)
        }
        return elements.map { it to distance(it.box) }.filter { it.second < 0.03f }.sortedBy { it.second }.map { it.first }
    }

    /** Removes elements. Text is removed from its paragraph, leaving the rest of the page as it was. */
    fun delete(session: PdfSession, pageIndex: Int, elements: List<PdfElement>) {
        val page = pageIndex + 1
        // Each kind has its own numbering, so delete each group from the end: removing one of the
        // added items or pictures shifts the ones after it down.
        val groups = elements.groupBy { e ->
            when (e.source) {
                PdfElement.Source.ADDED_TEXT, PdfElement.Source.ADDED_IMAGE -> 0
                PdfElement.Source.IMAGE, PdfElement.Source.FORM -> 1
                PdfElement.Source.PARAGRAPH -> 2
            }
        }
        for (group in groups.values) {
            for (e in group.sortedByDescending { it.ref }) {
                when (e.source) {
                    PdfElement.Source.PARAGRAPH -> session.mutate("text_edit", mapOf("doc" to session.doc.toLong(), "page" to page, "paragraph" to e.ref, "text" to ""))
                    PdfElement.Source.ADDED_TEXT, PdfElement.Source.ADDED_IMAGE ->
                        session.mutate("content_delete", mapOf("doc" to session.doc.toLong(), "page" to page, "index" to e.ref))
                    PdfElement.Source.IMAGE, PdfElement.Source.FORM ->
                        session.mutate("image_edit", mapOf("doc" to session.doc.toLong(), "page" to page, "image" to e.ref, "action" to "delete"))
                }
            }
        }
    }

    /** Replaces a paragraph's or added text's words. Empty text deletes it. */
    fun replaceText(session: PdfSession, pageIndex: Int, element: PdfElement, text: String) {
        if (text == element.text) return
        val page = pageIndex + 1
        when (element.source) {
            PdfElement.Source.PARAGRAPH -> session.mutate("text_edit", mapOf(
                "doc" to session.doc.toLong(), "page" to page, "paragraph" to element.ref, "text" to text,
            ))
            PdfElement.Source.ADDED_TEXT -> if (text.isEmpty()) {
                session.mutate("content_delete", mapOf("doc" to session.doc.toLong(), "page" to page, "index" to element.ref))
            } else {
                session.mutate("content_update", mapOf("doc" to session.doc.toLong(), "page" to page, "index" to element.ref, "text" to text))
            }
            else -> error("Not text")
        }
    }

    /** Adds text with its top-left at ([x], [y]) on the page as shown (display 0–1). */
    fun addText(session: PdfSession, pageIndex: Int, x: Float, y: Float, text: String, sizePt: Float, rgb: Int, family: FontFamilyChoice) {
        val info = session.document().pages.getOrNull(pageIndex) ?: return
        session.mutate("page_add_text", mapOf(
            "doc" to session.doc.toLong(),
            "page" to pageIndex + 1,
            "text" to text,
            "at" to listOf(x * info.width, y * info.height),
            "width" to ((1f - x) * info.width).coerceAtLeast(sizePt * 4),
            "font" to when (family) { FontFamilyChoice.SERIF -> "times"; FontFamilyChoice.MONO -> "courier"; else -> "helvetica" },
            "size" to sizePt,
            "color" to colour(rgb),
        ))
    }

    /** Draws a picture filling [box] (display 0–1). */
    fun addImage(session: PdfSession, pageIndex: Int, box: Box, bitmap: Bitmap) {
        val info = session.document().pages.getOrNull(pageIndex) ?: return
        val file = File.createTempFile("oaf-image", ".png")
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            session.mutate("page_add_image", mapOf(
                "doc" to session.doc.toLong(),
                "page" to pageIndex + 1,
                "path" to file.absolutePath,
                "rect" to PageGeom.rect(box, info.width, info.height),
            ))
        } finally {
            file.delete()
        }
    }

    /** Which family a source font name belongs to, for keeping the look when adding text. */
    fun familyFor(fontName: String): FontFamilyChoice {
        val n = fontName.lowercase()
        return when {
            listOf("courier", "mono", "consol", "code").any { it in n } -> FontFamilyChoice.MONO
            listOf("times", "serif", "georgia", "garamond", "book", "roman", "cambria", "minion", "palatino").any { it in n } && "sans" !in n -> FontFamilyChoice.SERIF
            else -> FontFamilyChoice.SANS
        }
    }

    private fun colour(rgb: Int) = "#%06X".format(rgb and 0xFFFFFF)

    private fun rgb(hex: String): Int = runCatching { hex.removePrefix("#").toLong(16).toInt() }.getOrDefault(0)
}

private fun JSONArray?.floats(): List<Float> {
    val a = this ?: return emptyList()
    return (0 until a.length()).map { a.optDouble(it, 0.0).toFloat() }
}

private fun JSONArray?.objects(): List<JSONObject> {
    val a = this ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}
