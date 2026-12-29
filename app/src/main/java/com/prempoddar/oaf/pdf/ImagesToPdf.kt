package com.prempoddar.oaf.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.prempoddar.oaf.R
import io.github.artcraftandroid.pdfcraft.core.MobileSession
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** Pictures into a PDF: one per page, each page shaped to its picture. */
object ImagesToPdf {
    suspend fun make(context: Context, uris: List<Uri>, out: File) {
        val session = MobileSession()
        val files = ArrayList<File>()
        try {
            for (uri in uris) {
                coroutineContext.ensureActive()
                // Fail clearly rather than silently dropping a picture (or making an empty PDF).
                val bitmap = decodeScaled(context, uri, 2400)
                    ?: throw IOException(context.getString(R.string.pdf_image_unsupported))
                val file = File.createTempFile("oaf-picture", ".jpg")
                files += file
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
            if (files.isEmpty()) throw IOException(context.getString(R.string.pdf_image_unsupported))
            val created = JSONObject(session.execute("doc_create", toJson(mapOf(
                "from" to "images", "paths" to files.map { it.absolutePath }, "dpi" to 150,
            )).toString()))
            val doc = created.optLong("doc").toULong()
            try {
                session.execute("doc_save", toJson(mapOf(
                    "doc" to doc.toLong(), "path" to out.absolutePath, "full" to true,
                )).toString())
            } finally {
                runCatching { session.close(doc, true) }
            }
        } catch (t: Throwable) {
            out.delete()
            throw t
        } finally {
            files.forEach { it.delete() }
            runCatching { session.close() }
        }
    }

    private fun decodeScaled(context: Context, uri: Uri, max: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }
        val decoded: Bitmap = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            var sample = 1
            while (bounds.outWidth / sample > max || bounds.outHeight / sample > max) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
        } else {
            // Formats BitmapFactory cannot read (HEIF): ImageDecoder, software allocator so
            // the JPEG encoder stays happy. This path used to be unreachable.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = maxOf(info.size.width, info.size.height) / max.toFloat()
                if (scale > 1) d.setTargetSize(
                    (info.size.width / scale).toInt().coerceAtLeast(1),
                    (info.size.height / scale).toInt().coerceAtLeast(1),
                )
            }
        }
        // ImageDecoder already turns HEIF the right way; BitmapFactory does not.
        if (bounds.outWidth > 0) applyExifOrientation(context, uri, decoded) else decoded
    }.getOrNull()

    /** Turns the picture the way its EXIF orientation says, so portrait photos stay portrait. */
    private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }
}
