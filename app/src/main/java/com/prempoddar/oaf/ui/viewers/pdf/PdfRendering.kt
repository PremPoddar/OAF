package com.prempoddar.oaf.ui.viewers.pdf

import android.graphics.Bitmap
import android.util.LruCache
import com.prempoddar.oaf.pdf.PdfSession
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * Draws pages with the Rust engine, one at a time on its own thread, keeping recent bitmaps
 * within a slice of the app's memory. [invalidate] drops everything after a change.
 */
internal class RenderHost(private val session: PdfSession) : Closeable {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "pdf-render") }
    private val dispatcher = thread.asCoroutineDispatcher()
    private var generation = 0

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    suspend fun invalidate() = withContext(dispatcher) {
        generation++
        cache.evictAll()
    }

    /** Page [index] [width] pixels wide. Widths are rounded so nearby zoom levels share bitmaps. */
    suspend fun render(index: Int, width: Int): Bitmap? = withContext(dispatcher) {
        val page = session.document().pages.getOrNull(index) ?: return@withContext null
        val w = ((width + 127) / 128 * 128).coerceIn(128, 4096)
        val key = "$generation:$index:$w"
        cache.get(key)?.let { return@withContext it }
        draw(index, w / page.width)?.also { cache.put(key, it) }
    }

    private fun draw(index: Int, scale: Float): Bitmap? {
        fun attempt(s: Float): Bitmap? {
            val image = runCatching { session.engine.renderPage(session.doc, index.toUInt(), s, null) }.getOrNull() ?: return null
            if (image.width == 0u || image.height == 0u) return null
            return runCatching {
                Bitmap.createBitmap(image.width.toInt(), image.height.toInt(), Bitmap.Config.ARGB_8888)
                    .also { it.copyPixelsFromBuffer(ByteBuffer.wrap(image.rgba)) }
            }.getOrNull()
        }
        return attempt(scale) ?: run {
            // Out of memory at this size: clear the cache and try a smaller one.
            cache.evictAll()
            attempt(scale / 2)
        }
    }

    override fun close() {
        thread.execute { cache.evictAll() }
        thread.shutdown()
    }
}
