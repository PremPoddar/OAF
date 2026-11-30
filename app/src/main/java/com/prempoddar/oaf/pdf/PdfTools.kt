package com.prempoddar.oaf.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import io.github.artcraftandroid.pdfcraft.core.MobileSession
import org.json.JSONObject
import java.io.File

/** A form field's box on one page. Radio groups have one per button, each with its own [onValue]. */
class PdfField(
    val name: String, val kind: Kind, val page: Int, val box: Box, val value: String, val readOnly: Boolean,
    val options: List<String> = emptyList(), val multiline: Boolean = false, val maxLength: Int = -1,
    val onValue: String? = null, val checked: Boolean = false,
) {
    enum class Kind { TEXT, CHECK, RADIO, CHOICE, SIGNATURE, BUTTON }
}

object PdfForms {
    fun fields(session: PdfSession): List<PdfField> {
        val info = session.document()
        return session.engine.widgets(session.doc).mapNotNull { w ->
            val page = w.page.toInt()
            val size = info.pages.getOrNull(page) ?: return@mapNotNull null
            val kind = when (w.kind) {
                "text" -> PdfField.Kind.TEXT
                "checkbox" -> PdfField.Kind.CHECK
                "radio" -> PdfField.Kind.RADIO
                "combo", "list" -> PdfField.Kind.CHOICE
                "signature" -> PdfField.Kind.SIGNATURE
                else -> PdfField.Kind.BUTTON
            }
            // The engine gives export and display text in pairs; people pick by display text.
            val labels = w.options.chunked(2).map { pair -> pair.getOrElse(1) { pair[0] } }
            PdfField(
                w.field, kind, page, PageGeom.boxOf(w.rect, size.width, size.height),
                w.value.orEmpty(), w.readOnly, labels, w.multiline, w.maxLength?.toInt() ?: -1,
                w.export, w.on,
            )
        }
    }

    /** Sets a text or choice field. */
    fun setText(session: PdfSession, name: String, value: String) = fill(session, name, value)

    /** Checks or unchecks a check box or radio button. */
    fun setChecked(session: PdfSession, name: String, onValue: String?, checked: Boolean) {
        val widget = session.engine.widgets(session.doc).firstOrNull { it.field == name } ?: return
        when (widget.kind) {
            "checkbox" -> fill(session, name, checked)
            "radio" -> if (checked && onValue != null) fill(session, name, onValue) else fill(session, name, JSONObject.NULL)
        }
    }

    private fun fill(session: PdfSession, name: String, value: Any) {
        session.mutate("form_fill", mapOf(
            "doc" to session.doc.toLong(),
            "values" to mapOf(name to value),
        ))
    }

    /** Turns the form into ordinary page content, so it can't be changed any more. */
    fun flatten(session: PdfSession) {
        session.mutate("doc_flatten", mapOf("doc" to session.doc.toLong(), "comments" to false, "fields" to true))
    }
}

class OutlineItem(val title: String, val level: Int, val page: Int?)

object PdfPages {
    fun outline(session: PdfSession): List<OutlineItem> =
        session.engine.outline(session.doc).map { OutlineItem(it.title.trim(), it.level.toInt(), it.page?.toInt()) }

    fun rotate(session: PdfSession, pages: Collection<Int>, degrees: Int) = session.mutate("page_rotate", mapOf(
        "doc" to session.doc.toLong(), "pages" to pages.sorted().map { it + 1 }, "degrees" to degrees,
    ))

    fun delete(session: PdfSession, pages: Collection<Int>) {
        require(pages.size < session.pageCount) { "A PDF needs at least one page" }
        session.mutate("page_delete", mapOf("doc" to session.doc.toLong(), "pages" to pages.sorted().map { it + 1 }))
    }

    /** Moves page [from] so it ends up at position [to]. */
    fun move(session: PdfSession, from: Int, to: Int) {
        if (from == to) return
        session.mutate("page_move", mapOf("doc" to session.doc.toLong(), "pages" to listOf(from + 1), "to" to to + 1))
    }

    /** A blank page after [after] (-1 for the start), the size of its neighbour. */
    fun insertBlank(session: PdfSession, after: Int) {
        session.mutate("page_insert_blank", mapOf("doc" to session.doc.toLong(), "at" to after + 2))
    }

    fun duplicate(session: PdfSession, index: Int) {
        session.mutate("page_duplicate", mapOf("doc" to session.doc.toLong(), "pages" to listOf(index + 1)))
    }

    /** Writes [pages] (in that order) to a new PDF. */
    fun extract(session: PdfSession, pages: List<Int>, out: File) {
        session.execute("page_extract", mapOf(
            "doc" to session.doc.toLong(), "pages" to pages.sorted().map { it + 1 }, "out" to out.absolutePath,
        ))
    }

    /** One PDF per page in [dir], named "[base] - page N.pdf"; returns them in order. */
    fun split(session: PdfSession, dir: File, base: String): List<File> = (0 until session.pageCount).map { i ->
        File(dir, "$base - page ${i + 1}.pdf").also { extract(session, listOf(i), it) }
    }

    /**
     * Makes the file smaller by downsampling pictures and recompressing them (Acrobat's Reduce
     * File Size); text and drawings are untouched. Returns how many pictures changed.
     */
    fun compressImages(session: PdfSession): Int {
        val tmp = File.createTempFile("oaf-small", ".pdf")
        return try {
            val out = session.execute("doc_optimize", mapOf(
                "doc" to session.doc.toLong(), "path" to tmp.absolutePath, "preset" to "standard",
            ))
            if (out.optLong("bytes_after") >= out.optLong("bytes_before")) return 0
            session.replaceWith(tmp)
            out.optInt("images_resampled") + out.optInt("images_recompressed")
        } finally {
            tmp.delete()
        }
    }

    /** [text] across every page, faint and diagonal. */
    fun watermark(session: PdfSession, text: String, opacity: Float = 0.15f) {
        session.mutate("doc_watermark", mapOf(
            "doc" to session.doc.toLong(), "text" to text, "opacity" to opacity,
        ))
    }

    /** Adds every page of [other] at the end. */
    fun append(session: PdfSession, other: File) {
        session.mutate("page_insert_file", mapOf(
            "doc" to session.doc.toLong(), "path" to other.absolutePath, "at" to session.pageCount + 1,
        ))
    }
}

/** Pictures into a PDF: one per page, each page shaped to its picture. */
object ImagesToPdf {
    fun make(context: Context, uris: List<Uri>, out: File) {
        val session = MobileSession()
        val files = ArrayList<File>()
        try {
            for (uri in uris) {
                val bitmap = decodeScaled(context, uri, 2400) ?: continue
                val file = File.createTempFile("oaf-picture", ".jpg")
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                files += file
            }
            if (files.isEmpty()) return
            val created = JSONObject(session.execute("doc_create", toJson(mapOf(
                "from" to "images", "paths" to files.map { it.absolutePath }, "dpi" to 150,
            )).toString()))
            val doc = created.optLong("doc").toULong()
            session.execute("doc_save", toJson(mapOf(
                "doc" to doc.toLong(), "path" to out.absolutePath, "full" to true,
            )).toString())
            runCatching { session.close(doc, true) }
        } finally {
            files.forEach { it.delete() }
        }
    }

    private fun decodeScaled(context: Context, uri: Uri, max: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > max || bounds.outHeight / sample > max) sample *= 2
        val bitmap = context.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        // ImageDecoder copes with formats BitmapFactory cannot (HEIF); its software allocator keeps
        // the JPEG encoder happy.
        if (bitmap.width > 0) bitmap else ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = maxOf(info.size.width, info.size.height) / max.toFloat()
            if (scale > 1) d.setTargetSize((info.size.width / scale).toInt(), (info.size.height / scale).toInt())
        }
    }.getOrNull()
}
