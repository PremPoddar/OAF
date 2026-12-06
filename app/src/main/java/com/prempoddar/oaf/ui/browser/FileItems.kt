package com.prempoddar.oaf.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as UiSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.format.Detector
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.LocalAppearance
import com.prempoddar.oaf.ui.familyColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.zip.ZipFile

/** A file or folder as the browser shows it; [kind] is null for folders. */
class Entry(
    val file: File, val kind: FileKind?, val size: Long, val modified: Long, val children: Int,
    /** Android's media index entry, when known: its thumbnails are ready-made and quick. */
    val media: android.net.Uri? = null,
) {
    val isDir get() = kind == null
}

fun kindOf(f: File): FileKind = Detector.detect(f.name, null, ByteArray(0)).kind

/** Reads what the list needs in one go, off the main thread. */
fun entryOf(f: File): Entry {
    val dir = f.isDirectory
    return Entry(f, if (dir) null else kindOf(f), if (dir) 0 else f.length(), f.lastModified(), if (dir) f.list()?.size ?: 0 else 0)
}

private val thumbs = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}
private val thumbDispatcher = Dispatchers.IO.limitedParallelism(4)

/** What a tile can show: a picture, a lock for a file that needs a password, or null. */
sealed interface Thumb {
    class Image(val bitmap: ImageBitmap) : Thumb
    data object Locked : Thumb
}

/**
 * A small preview of the file's contents (pictures, videos, song covers, app icons, documents'
 * first pages, books' covers…), a lock for password-protected files, or null when there is no
 * preview or previews are turned off.
 */
@Composable
fun rememberThumbnail(file: File, kind: FileKind?, px: Int = 256, media: android.net.Uri? = null): Thumb? {
    val context = LocalContext.current
    val types by AppGraph.thumbTypes.collectAsStateWithLifecycle()
    val canPreview = thumbTypeOf(kind)?.let { it in types } == true
    val thumb by produceState<Thumb?>(null, file.path, file.lastModified(), canPreview) {
        if (!canPreview) { value = null; return@produceState }
        val key = file.path + ":" + file.lastModified() + ":" + px
        thumbs.get(key)?.let { value = Thumb.Image(it.asImageBitmap()); return@produceState }
        val k = kind ?: return@produceState
        value = withContext(thumbDispatcher) {
            val encrypted = needsPassword(file, k)
            // Office and OpenDocument files cannot be previewed while encrypted; a PDF may still
            // open when only its owner password is set, so let the renderer decide.
            if (encrypted && k != FileKind.PDF) return@withContext Thumb.Locked
            try {
                (media?.let { runCatching { context.contentResolver.loadThumbnail(it, Size(px, px), null) }.getOrNull() }
                    ?: loadThumb(context, file, k, px))
                    ?.also { thumbs.put(key, it) }?.let { Thumb.Image(it.asImageBitmap()) }
            } catch (e: SecurityException) {
                if (encrypted) Thumb.Locked else null
            } catch (e: Exception) {
                null
            }
        }
    }
    return thumb
}

/** Encrypted files are a different container, so their readers would only fail. */
private fun needsPassword(file: File, kind: FileKind): Boolean = try {
    when (kind) {
        FileKind.PDF -> file.inputStream().use { s ->
            // The trailer holds /Encrypt, and readers would refuse the page without a password.
            s.channel.position(maxOf(0L, file.length() - 8192L))
            String(s.readBytes(), Charsets.ISO_8859_1).contains("/Encrypt")
        }
        FileKind.DOCX, FileKind.XLSX, FileKind.PPTX -> file.inputStream().use { s ->
            val head = ByteArray(8)
            s.read(head) == 8 && head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte() &&
                head[2] == 0x11.toByte() && head[3] == 0xE0.toByte()
        }
        FileKind.ODT, FileKind.ODS, FileKind.ODP -> ZipFile(file).use { zip ->
            zip.getEntry("META-INF/manifest.xml")?.let { e ->
                zip.getInputStream(e).use { it.readBytes().decodeToString().contains("encryption-data") }
            } ?: false
        }
        else -> false
    }
} catch (e: Exception) {
    // Unreadable is shown as no preview; the lock is only for a password we know about.
    false
}

private fun loadThumb(context: Context, file: File, kind: FileKind, px: Int): Bitmap? {
    val size = Size(px, px)
    return when (kind) {
        FileKind.IMAGE -> ThumbnailUtils.createImageThumbnail(file, size, null)
        FileKind.VIDEO -> ThumbnailUtils.createVideoThumbnail(file, size, null)
        FileKind.AUDIO -> ThumbnailUtils.createAudioThumbnail(file, size, null)
        FileKind.APK -> context.packageManager.getPackageArchiveInfo(file.path, 0)?.applicationInfo?.let { ai ->
            ai.sourceDir = file.path
            ai.publicSourceDir = file.path
            ai.loadIcon(context.packageManager).toBitmap(px / 2, px / 2)
        }
        else -> DocThumbs.load(context, file, kind, px)
    }
}

/** The coloured tile beside a name: a folder, a preview, a lock, or the file type. */
@Composable
fun KindMark(kind: FileKind?, file: File? = null, size: Dp = 44.dp, media: android.net.Uri? = null, filled: Boolean = false) {
    val paper = LocalPaper.current
    val color = if (kind == null) MaterialTheme.colorScheme.primary else familyColor(kind, paper.dark)
    val thumb = if (file != null) rememberThumbnail(file, kind, media = media) else null
    // Type labels and locks have nothing to fill the tile, so give them a tint to sit on.
    val labelTile = kind != null && thumb !is Thumb.Image
    Box(
        Modifier.size(size).clip(MaterialTheme.shapes.medium)
            .then(
                if (labelTile) Modifier.background(color.copy(alpha = if (paper.dark) 0.22f else 0.16f))
                else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            thumb is Thumb.Image -> Image(thumb.bitmap, null, contentScale = if (kind == FileKind.APK) ContentScale.Fit else ContentScale.Crop, alignment = if (isPage(kind)) Alignment.TopCenter else Alignment.Center, modifier = Modifier.fillMaxSize().then(if (kind == FileKind.APK) Modifier.padding(6.dp) else Modifier))
            thumb == Thumb.Locked -> Icon(Icons.Rounded.Lock, null, tint = color, modifier = Modifier.fillMaxSize(0.4f))
            kind == null -> FolderGlyph(color, paper.dark, filled, Modifier.fillMaxSize())
            else -> Text(extLabel(kind), style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

/** A macOS-style folder: a tab behind a glossy pocket in the theme colour. */
@Composable
private fun FolderGlyph(color: Color, dark: Boolean, filled: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val left = w * 0.06f
        val right = w * 0.94f
        val top = h * 0.20f
        val bottom = h * 0.80f
        val radius = w * 0.085f
        val tabEnd = left + (right - left) * 0.42f
        val bodyTop = top + (bottom - top) * 0.22f
        val pocketTop = top + (bottom - top) * 0.40f

        // The pocket is the plain theme colour; the tab sits a touch darker for depth.
        val back = lerp(color, Color.Black, if (dark) 0.16f else 0.14f)
        val backBottom = lerp(color, Color.Black, if (dark) 0.26f else 0.24f)

        val tabPath = Path().apply {
            moveTo(left + radius, top)
            lineTo(tabEnd - radius, top)
            quadraticBezierTo(tabEnd, top, tabEnd + radius, bodyTop)
            lineTo(right - radius, bodyTop)
            quadraticBezierTo(right, bodyTop, right, bodyTop + radius)
            lineTo(right, bottom - radius)
            quadraticBezierTo(right, bottom, right - radius, bottom)
            lineTo(left + radius, bottom)
            quadraticBezierTo(left, bottom, left, bottom - radius)
            lineTo(left, top + radius)
            quadraticBezierTo(left, top, left + radius, top)
            close()
        }
        drawPath(
            tabPath,
            Brush.verticalGradient(
                colors = listOf(back, backBottom),
                startY = top,
                endY = bottom,
            ),
        )

        // Papers peeking out of a folder that has something in it.
        if (filled) {
            val paper = lerp(color, Color.White, if (dark) 0.70f else 0.88f)
            val rule = lerp(color, Color.Black, if (dark) 0.30f else 0.22f).copy(alpha = 0.30f)
            val sheetW = (right - left) * 0.34f
            val sheetH = (pocketTop - top) * 0.78f
            val corner = CornerRadius(radius * 0.55f, radius * 0.55f)
            fun sheet(x: Float, y: Float) {
                drawRoundRect(paper, Offset(x, y), UiSize(sheetW, sheetH), corner)
                val lineStart = x + sheetW * 0.16f
                val lineEnd = x + sheetW * 0.84f
                val stroke = (h * 0.014f).coerceAtLeast(1f)
                drawLine(rule, Offset(lineStart, y + sheetH * 0.32f), Offset(lineEnd, y + sheetH * 0.32f), stroke, StrokeCap.Round)
                drawLine(rule, Offset(lineStart, y + sheetH * 0.56f), Offset(lineEnd, y + sheetH * 0.56f), stroke, StrokeCap.Round)
            }
            sheet(left + (right - left) * 0.16f, top + (bottom - top) * 0.17f)
            sheet(left + (right - left) * 0.50f, top + (bottom - top) * 0.23f)
        }

        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(color, lerp(color, Color.Black, if (dark) 0.10f else 0.08f)),
                startY = pocketTop,
                endY = bottom,
            ),
            topLeft = Offset(left, pocketTop),
            size = UiSize(right - left, bottom - pocketTop),
            cornerRadius = CornerRadius(radius, radius),
        )

        drawLine(
            color = Color.White.copy(alpha = if (dark) 0.30f else 0.50f),
            start = Offset(left + radius, pocketTop + h * 0.018f),
            end = Offset(right - radius, pocketTop + h * 0.018f),
            strokeWidth = (h * 0.012f).coerceAtLeast(1f),
            cap = StrokeCap.Round,
        )
    }
}

/** One line that slides when it doesn't fit, with the file's extension fixed at the end. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileNameText(
    name: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
    center: Boolean = true,
) {
    val dot = name.lastIndexOf('.')
    val hasExt = dot in 1 until name.lastIndex
    val base = if (hasExt) name.substring(0, dot) else name
    val ext = if (hasExt) name.substring(dot) else ""
    val scroll = LocalAppearance.current.scrollNames
    Layout(
        modifier = modifier,
        content = {
            Text(
                base,
                style = style, color = color, maxLines = 1, softWrap = false,
                overflow = if (scroll) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = if (scroll) Modifier.basicMarquee(spacing = MarqueeSpacing(24.dp)) else Modifier,
            )
            if (hasExt) Text(ext, style = style, color = color, maxLines = 1, softWrap = false)
        },
    ) { measurables, constraints ->
        val extPlaceable = if (hasExt) measurables[1].measure(Constraints()) else null
        val extWidth = extPlaceable?.width ?: 0
        // The base name scrolls only in the space left by the fixed extension.
        val basePlaceable = measurables[0].measure(Constraints(maxWidth = (constraints.maxWidth - extWidth).coerceAtLeast(0)))
        val contentWidth = basePlaceable.width + extWidth
        val width = maxOf(contentWidth, constraints.minWidth)
        val height = maxOf(basePlaceable.height, extPlaceable?.height ?: 0)
        layout(width, height) {
            val x = if (center) (width - contentWidth) / 2 else 0
            basePlaceable.place(x, 0)
            extPlaceable?.place(x + basePlaceable.width, 0)
        }
    }
}

fun extLabel(k: FileKind) = when (k) {
    FileKind.PDF -> "PDF"; FileKind.DOCX, FileKind.DOC -> "DOC"; FileKind.ODT -> "ODT"; FileKind.RTF -> "RTF"; FileKind.EPUB -> "EPUB"
    FileKind.XLSX, FileKind.XLS -> "XLS"; FileKind.ODS -> "ODS"; FileKind.CSV, FileKind.TSV -> "CSV"
    FileKind.PPTX, FileKind.PPT -> "PPT"; FileKind.ODP -> "ODP"; FileKind.MARKDOWN -> "MD"; FileKind.HTML -> "HTML"
    FileKind.JSON -> "{ }"; FileKind.XML -> "XML"; FileKind.YAML -> "YML"; FileKind.CODE -> "</>"; FileKind.TEXT -> "TXT"
    FileKind.IMAGE -> "IMG"; FileKind.SVG -> "SVG"; FileKind.AUDIO -> "♪"; FileKind.VIDEO -> "▶"
    FileKind.ZIP, FileKind.SEVEN_Z, FileKind.TAR, FileKind.GZIP, FileKind.BZIP2, FileKind.XZ, FileKind.RAR -> "ZIP"
    FileKind.APK -> "APK"; FileKind.FONT -> "Aa"; FileKind.UNKNOWN -> "•••"
}

private val dateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

fun describe(e: Entry, extra: String? = null): String = listOfNotNull(
    if (e.isDir) "${e.children} item${if (e.children == 1) "" else "s"}" else humanSize(e.size),
    dateFormat.format(Date(e.modified)),
    extra,
).joinToString(" · ")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(e: Entry, selected: Boolean, selecting: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, extra: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clip(MaterialTheme.shapes.large)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = { Haptics.select(); onLongClick() })
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            KindMark(e.kind, e.file, media = e.media, filled = e.children > 0)
            if (selected) Icon(
                Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.BottomEnd).size(18.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surface),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FileNameText(e.file.name, MaterialTheme.typography.titleMedium, Modifier.fillMaxWidth(), center = false)
            Text(remember(e, extra) { describe(e, extra) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!selecting) trailing()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileCell(e: Entry, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val paper = LocalPaper.current
    val color = if (e.kind == null) MaterialTheme.colorScheme.primary else familyColor(e.kind, paper.dark)
    val thumb = rememberThumbnail(e.file, e.kind, 384, e.media)
    // Type labels and locks have nothing to fill the tile, so give them a tint to sit on.
    val labelTile = e.kind != null && thumb !is Thumb.Image
    Column(
        Modifier.padding(4.dp).clip(MaterialTheme.shapes.large)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = { Haptics.select(); onLongClick() }),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large)
                .then(
                    if (labelTile) Modifier.background(color.copy(alpha = if (paper.dark) 0.22f else 0.16f))
                    else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                thumb is Thumb.Image && e.kind != FileKind.APK -> {
                    Image(thumb.bitmap, null, contentScale = ContentScale.Crop, alignment = if (isPage(e.kind)) Alignment.TopCenter else Alignment.Center, modifier = Modifier.fillMaxSize())
                    if (e.kind == FileKind.VIDEO) Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
                thumb is Thumb.Image -> Image(thumb.bitmap, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(12.dp))
                thumb == Thumb.Locked -> Icon(Icons.Rounded.Lock, null, tint = color, modifier = Modifier.fillMaxSize(0.34f))
                e.kind == null -> FolderGlyph(color, paper.dark, e.children > 0, Modifier.fillMaxSize())
                else -> Text(extLabel(e.kind), style = MaterialTheme.typography.headlineLarge, color = color, maxLines = 1, softWrap = false)
            }
            if (selected) Icon(Icons.Rounded.CheckCircle, "Selected", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        FileNameText(e.file.name, MaterialTheme.typography.bodyMedium, Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp))
    }
}
