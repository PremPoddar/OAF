package com.prempoddar.oaf.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import io.github.artcraftandroid.pdfcraft.core.MobileSession
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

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

    private fun decodeScaled(context: Context, uri: Uri, max: Int): Bitmap? = runCatching {        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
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

/** Maps Kotlin values to JSON, as the engine's helpers do. */
private fun toJson(value: Any?): Any = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply { for ((k, v) in value) if (v != null) put(k.toString(), toJson(v)) }
    is Iterable<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    is IntArray -> JSONArray().apply { value.forEach { put(it) } }
    is FloatArray -> JSONArray().apply { value.forEach { put(it.toDouble()) } }
    is DoubleArray -> JSONArray().apply { value.forEach { put(it) } }
    is Array<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    is Float -> value.toDouble()
    is UInt -> value.toLong()
    is ULong -> value.toLong()
    is Int -> value.toLong()
    else -> value
}
