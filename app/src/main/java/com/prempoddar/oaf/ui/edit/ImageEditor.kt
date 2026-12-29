package com.prempoddar.oaf.ui.edit

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Deblur
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Vignette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.edit.EditGeometry
import com.prempoddar.oaf.edit.ImageEffects
import com.prempoddar.oaf.edit.ImageMetadata
import com.prempoddar.oaf.edit.ImageOps
import com.prempoddar.oaf.edit.LocationInput
import com.prempoddar.oaf.edit.Rect
import com.prempoddar.oaf.edit.Smart
import com.prempoddar.oaf.edit.formatCoordinate
import com.prempoddar.oaf.edit.formatCoordinateInput
import com.prempoddar.oaf.edit.parseLocationInput
import com.prempoddar.oaf.edit.readImageMetadata
import com.prempoddar.oaf.edit.readPickedMetadata
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.browser.humanSize
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.Swatch
import com.prempoddar.oaf.ui.design.sliding
import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the brush or box does in the Blur tool. */
private enum class Shape { BRUSH, BOX }

/** Colour changes waiting to be applied; shown live as a filter until then. */
private data class Look(
    val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f, val warmth: Float = 0f,
    val hue: Float = 0f, val preset: ImageEffects.Preset = ImageEffects.Preset.NONE,
) {
    val changed get() = this != Look()
    fun matrix() = preset.matrix().apply {
        postConcat(ImageOps.adjustMatrix(brightness, contrast, saturation, warmth))
        if (hue != 0f) postConcat(ImageEffects.hueMatrix(hue))
    }
    fun apply(b: Bitmap) = if (changed) ImageEffects.withMatrix(b, matrix()) else b
}

/** Colours offered for drawing and text. */
private val INKS = listOf(0xFFFFFFFF, 0xFF000000, 0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA, 0xFFEC407A).map { it.toInt() }

private val PREVIEW_BG = Color(0xFF121316)
private val DockMaxHeight = 268.dp

/**
 * Crop (with turn and flip), adjust colours, one-tap filters and effects, draw and write on it,
 * blur or hide parts, cut to a shape, fit into a frame, resize, edit details, remove the
 * background or read its text; save a copy.
 */
@Composable
fun ImageEditor(source: DocSource, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Result, not just a bitmap: a corrupt picture must show an error, not spin forever.
    // The pair also carries the original size so a downscale is never silent.
    val loadedResult by produceState<Result<Pair<Bitmap, Pair<Int, Int>>>?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching { source.open(context).use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) } }
                val bmp = com.prempoddar.oaf.media.Pictures.decode(context, source, 4096, software = true)
                    .let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
                val original = if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth to bounds.outHeight else bmp.width to bmp.height
                bmp to original
            }
        }
    }
    val loaded = loadedResult?.getOrNull()?.first
    val originalSize = loadedResult?.getOrNull()?.second
    val loadFailed = loadedResult?.isFailure == true
    var edits by remember { mutableStateOf<Bitmap?>(null) }
    val undo = remember { mutableStateListOf<Bitmap>() }
    val redo = remember { mutableStateListOf<Bitmap>() }
    val bitmap = edits ?: loaded
    var tool by rememberSaveable(source.uri.toString()) { mutableStateOf(EditorTool.CROP) }
    var busy by remember { mutableStateOf(false) }
    var saveSheet by remember { mutableStateOf(false) }

    // Tool state.
    var adjustGroup by remember { mutableIntStateOf(0) }
    var aspect by remember { mutableFloatStateOf(0f) }
    var crop by remember(bitmap) { mutableStateOf(bitmap?.let { Rect(0f, 0f, it.width.toFloat(), it.height.toFloat()) }) }
    var hideHow by remember { mutableStateOf(ImageOps.Hide.BLUR) }
    var shape by remember { mutableStateOf(Shape.BRUSH) }
    var strength by rememberSaveable(source.uri.toString()) { mutableFloatStateOf(0.5f) }
    var brushDp by rememberSaveable(source.uri.toString()) { mutableFloatStateOf(36f) }
    var box by remember { mutableStateOf<Rect?>(null) }
    val stroke = remember { mutableStateListOf<Offset>() }
    var look by remember { mutableStateOf(Look()) }
    var pen by remember { mutableStateOf(ImageEffects.Pen.PEN) }
    var ink by remember { mutableIntStateOf(INKS[2]) }
    var penDp by rememberSaveable(source.uri.toString()) { mutableFloatStateOf(6f) }
    var textAt by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var comparing by remember { mutableStateOf(false) }
    var watermarking by remember { mutableStateOf(false) }
    var readText by remember { mutableStateOf<String?>(null) }

    // Metadata state.
    var originalMeta by remember(source) { mutableStateOf(ImageMetadata()) }
    var taken by remember(source) { mutableStateOf<LocalDateTime?>(null) }
    var latText by rememberSaveable(source.uri.toString()) { mutableStateOf("") }
    var lonText by rememberSaveable(source.uri.toString()) { mutableStateOf("") }
    var caption by rememberSaveable(source.uri.toString()) { mutableStateOf("") }
    var metadataTouched by rememberSaveable(source.uri.toString()) { mutableStateOf(false) }
    var metadataMessage by remember(source) { mutableStateOf<String?>(null) }
    var metadataOpen by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var downscaleWarned by rememberSaveable(source.uri.toString()) { mutableStateOf(false) }
    // What was last saved, so dirty clears after a save and after undoing back to it.
    var cleanEdits by remember { mutableStateOf<Bitmap?>(null) }
    var cleanLook by remember { mutableStateOf(Look()) }
    var cleanMetadata by remember { mutableStateOf<ImageMetadata?>(null) }

    LaunchedEffect(source) {
        val m = withContext(Dispatchers.IO) { readImageMetadata(context, source) }
        originalMeta = m
        // Fill fields the user has not typed in yet, even if another field was edited
        // before this load finished — otherwise saving a caption would clear the GPS.
        if (taken == null) taken = m.taken
        if (latText.isEmpty()) latText = m.latitude?.let(::formatCoordinateInput).orEmpty()
        if (lonText.isEmpty()) lonText = m.longitude?.let(::formatCoordinateInput).orEmpty()
        if (caption.isEmpty()) caption = m.caption.orEmpty()
    }

    val pickMetadataFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            copying = true
            metadataMessage = null
            scope.launch {
                val found = withContext(Dispatchers.IO) { readPickedMetadata(context, uri) }
                val parts = mutableListOf<String>()
                if (found.taken != null) {
                    taken = found.taken
                    metadataTouched = true
                    parts += "date and time"
                }
                if (found.hasLocation) {
                    latText = formatCoordinateInput(found.latitude!!)
                    lonText = formatCoordinateInput(found.longitude!!)
                    metadataTouched = true
                    parts += "location"
                }
                metadataMessage = when {
                    parts.isEmpty() -> context.getString(R.string.editor_no_details_found)
                    parts.size == 2 -> context.getString(R.string.editor_copied_date_time_location)
                    parts[0] == "location" -> context.getString(R.string.editor_copied_location_only)
                    else -> context.getString(R.string.editor_copied_date_time_only)
                }
                if (parts.isEmpty()) Haptics.reject() else Haptics.confirm()
                copying = false
            }
        }
    }

    val locationInput = parseLocationInput(latText, lonText)
    val locationError = when (locationInput) {
        LocationInput.Invalid ->
            if (latText.isNotBlank() && lonText.isNotBlank()) stringResource(R.string.editor_lat_lon_range)
            else stringResource(R.string.editor_enter_both_lat_lon)
        else -> null
    }
    val metadataValid = locationError == null
    val editedMetadata = ImageMetadata(
        taken = taken,
        latitude = (locationInput as? LocationInput.Valid)?.latitude,
        longitude = (locationInput as? LocationInput.Valid)?.longitude,
        caption = caption.trim().takeIf { it.isNotEmpty() },
    )
    val dirty = edits !== cleanEdits || look != cleanLook || (metadataTouched && editedMetadata != cleanMetadata)
    val infoName = stringResource(R.string.common_name)
    val infoDimensions = stringResource(R.string.editor_dimensions)
    val infoFormat = stringResource(R.string.editor_format)
    val infoSize = stringResource(R.string.common_size)
    val infoUnknown = stringResource(R.string.editor_unknown)
    val info = remember(source, loaded, infoName, infoDimensions, infoFormat, infoSize, infoUnknown) {
        buildList {
            add(infoName to source.name)
            loaded?.let { add(infoDimensions to "${it.width} × ${it.height}") }
            val ext = source.name.substringAfterLast('.', "").lowercase()
            val format = when (ext) {
                "jpg", "jpeg" -> "JPEG"
                "png" -> "PNG"
                "webp" -> "WebP"
                else -> source.mime?.substringAfter('/')?.uppercase() ?: ext.uppercase().ifEmpty { infoUnknown }
            }
            add(infoFormat to format)
            if (source.size > 0) add(infoSize to humanSize(source.size))
        }
    }

    fun trimHistory(list: MutableList<Bitmap>) {
        while (list.size > 12) list.removeAt(0)
        while (list.size > 1 && list.sumOf { it.byteCount.toLong() } > 256L * 1024 * 1024) list.removeAt(0)
    }

    fun push(from: Bitmap, next: Bitmap) {
        undo.add(from)
        trimHistory(undo)
        redo.clear()
        edits = next
    }

    fun smart(label: String, op: suspend (Bitmap) -> Bitmap) {
        if (busy) return
        val b = bitmap ?: return
        busy = true
        scope.launch {
            runCatching { op(b) }.onSuccess { next -> push(b, next); Haptics.confirm() }
                .onFailure { Haptics.reject(); Toast.makeText(context, context.getString(R.string.editor_smart_failed, label, Smart.explain(context, it)), Toast.LENGTH_LONG).show() }
            busy = false
        }
    }

    fun apply(op: (Bitmap) -> Bitmap) {
        // Serialize: a second op starting from the same bitmap would silently lose the first.
        if (busy) return
        val b = bitmap ?: return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { op(b) } }
            result.onSuccess { push(b, it) }.onFailure {
                Haptics.reject()
                Toast.makeText(context, if (it is OutOfMemoryError) context.getString(R.string.editor_image_too_large_memory) else context.getString(R.string.editor_op_failed), Toast.LENGTH_LONG).show()
            }
            busy = false
        }
    }

    fun undoEdit() {
        val cur = bitmap ?: return
        if (undo.isEmpty() || busy) return
        redo.add(cur)
        trimHistory(redo)
        val target = undo.removeAt(undo.lastIndex)
        edits = if (target === loaded) null else target
    }

    fun redoEdit() {
        val cur = bitmap ?: return
        if (redo.isEmpty() || busy) return
        undo.add(cur)
        trimHistory(undo)
        edits = redo.removeAt(redo.lastIndex)
    }

    fun chooseDateTime() {
        val base = taken ?: LocalDateTime.now()
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                taken = LocalDateTime.of(y, m + 1, d, h, min)
                metadataTouched = true
            }, base.hour, base.minute, DateFormat.is24HourFormat(context)).show()
        }, base.year, base.monthValue - 1, base.dayOfMonth).show()
    }

    @Composable
    fun Preview(modifier: Modifier) {
        // The edges of the screen belong to the picture here, not to the back gesture, so crop
        // handles and brush strokes near them don't close the editor.
        BoxWithConstraints(modifier.background(PREVIEW_BG).systemGestureExclusion().padding(horizontal = 16.dp, vertical = 10.dp)) {
            val b = if (comparing) loaded else bitmap
            if (b == null) {
                if (loadFailed) Text(stringResource(R.string.media_image_decode_failed), color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                else CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            } else {
                val density = LocalDensity.current
                val boxW = constraints.maxWidth.toFloat(); val boxH = constraints.maxHeight.toFloat()
                val shown = EditGeometry.fit(b.width, b.height, boxW, boxH)
                val image = remember(b) { b.asImageBitmap() }
                val filter = if (look.changed && !comparing) ColorFilter.colorMatrix(ColorMatrix(look.matrix().array)) else null
                Image(image, null, contentScale = ContentScale.Fit, colorFilter = filter, modifier = Modifier.fillMaxSize())
                fun toScreen(r: Rect) = Rect(
                    shown.left + r.left / b.width * shown.width, shown.top + r.top / b.height * shown.height,
                    shown.left + r.right / b.width * shown.width, shown.top + r.bottom / b.height * shown.height,
                )
                val reach = with(density) { 36.dp.toPx() }
                if (tool == EditorTool.CROP) crop?.let { c ->
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(b, aspect) {
                            var grab = Grab.NONE
                            detectDragGestures(
                                onDragStart = { o -> grab = grabAt(toScreen(crop!!), o, reach) },
                            ) { change, d ->
                                change.consume()
                                val cur = crop ?: return@detectDragGestures
                                crop = dragCrop(cur, grab, d.x / shown.width * b.width, d.y / shown.height * b.height, b.width, b.height, aspect)
                            }
                        },
                    ) {
                        val s = toScreen(c)
                        val shade = Color.Black.copy(alpha = 0.6f)
                        drawRect(shade, Offset(0f, 0f), Size(size.width, s.top))
                        drawRect(shade, Offset(0f, s.bottom), Size(size.width, size.height - s.bottom))
                        drawRect(shade, Offset(0f, s.top), Size(s.left, s.height))
                        drawRect(shade, Offset(s.right, s.top), Size(size.width - s.right, s.height))
                        drawRect(Color.White, Offset(s.left, s.top), Size(s.width, s.height), style = Stroke(1.5.dp.toPx()))
                        for (i in 1..2) {
                            drawLine(Color.White.copy(alpha = 0.45f), Offset(s.left + s.width * i / 3, s.top), Offset(s.left + s.width * i / 3, s.bottom))
                            drawLine(Color.White.copy(alpha = 0.45f), Offset(s.left, s.top + s.height * i / 3), Offset(s.right, s.top + s.height * i / 3))
                        }
                        // L-shaped corners and short bars on the sides, like a camera app's crop frame.
                        val arm = 22.dp.toPx(); val t = 4.dp.toPx()
                        listOf(Offset(s.left, s.top) to Offset(1f, 1f), Offset(s.right, s.top) to Offset(-1f, 1f), Offset(s.left, s.bottom) to Offset(1f, -1f), Offset(s.right, s.bottom) to Offset(-1f, -1f)).forEach { (p, dir) ->
                            drawLine(Color.White, p, p + Offset(arm * dir.x, 0f), t)
                            drawLine(Color.White, p, p + Offset(0f, arm * dir.y), t)
                        }
                        val mid = Offset((s.left + s.right) / 2, (s.top + s.bottom) / 2)
                        drawLine(Color.White, Offset(mid.x - arm / 2, s.top), Offset(mid.x + arm / 2, s.top), t)
                        drawLine(Color.White, Offset(mid.x - arm / 2, s.bottom), Offset(mid.x + arm / 2, s.bottom), t)
                        drawLine(Color.White, Offset(s.left, mid.y - arm / 2), Offset(s.left, mid.y + arm / 2), t)
                        drawLine(Color.White, Offset(s.right, mid.y - arm / 2), Offset(s.right, mid.y + arm / 2), t)
                    }
                }
                if (tool == EditorTool.BLUR) {
                    val brushPx = with(density) { brushDp.dp.toPx() }
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(b, hideHow, shape, strength, brushPx) {
                            var start = Offset.Zero
                            detectDragGestures(
                                onDragStart = { o -> start = o; box = null; stroke.clear(); stroke += o },
                                onDragCancel = { box = null; stroke.clear() },
                                onDragEnd = {
                                    val how = hideHow; val k = strength
                                    if (shape == Shape.BOX) box?.let { r -> apply { ImageOps.hide(it, r, how, k) } }
                                    else {
                                        val pts = stroke.map { EditGeometry.toImage(shown, b.width, b.height, it.x, it.y) }
                                        val width = brushPx / shown.width * b.width
                                        apply { ImageOps.hideStroke(it, pts, width, how, k) }
                                    }
                                    box = null; stroke.clear()
                                },
                            ) { change, _ ->
                                change.consume()
                                if (shape == Shape.BOX) {
                                    val (x1, y1) = EditGeometry.toImage(shown, b.width, b.height, start.x, start.y)
                                    val (x2, y2) = EditGeometry.toImage(shown, b.width, b.height, change.position.x, change.position.y)
                                    box = Rect(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
                                } else stroke += change.position
                            }
                        },
                    ) {
                        box?.let { r ->
                            val s = toScreen(r)
                            drawRect(Color.White.copy(alpha = 0.3f), Offset(s.left, s.top), Size(s.width, s.height))
                            drawRect(Color.White, Offset(s.left, s.top), Size(s.width, s.height), style = Stroke(2.dp.toPx()))
                        }
                        if (stroke.isNotEmpty()) {
                            val path = Path().apply { moveTo(stroke[0].x, stroke[0].y); stroke.drop(1).forEach { lineTo(it.x, it.y) } }
                            drawPath(path, Color.White.copy(alpha = 0.45f), style = Stroke(brushPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }
                if (tool == EditorTool.DRAW && !comparing) {
                    val penPx = with(density) { penDp.dp.toPx() }
                    val toImageWidth = penPx / shown.width * b.width
                    Canvas(
                        Modifier.fillMaxSize()
                            .pointerInput(b, pen) { if (pen == ImageEffects.Pen.TEXT) detectTapGestures { o -> textAt = EditGeometry.toImage(shown, b.width, b.height, o.x, o.y) } }
                            .pointerInput(b, pen, ink, penPx) {
                                if (pen == ImageEffects.Pen.TEXT) return@pointerInput
                                detectDragGestures(
                                    onDragStart = { o -> stroke.clear(); stroke += o },
                                    onDragCancel = { stroke.clear() },
                                    onDragEnd = {
                                        val pts = stroke.map { EditGeometry.toImage(shown, b.width, b.height, it.x, it.y) }
                                        val mark = ImageEffects.Mark(pen, pts, ink, toImageWidth)
                                        apply { ImageEffects.draw(it, listOf(mark)) }
                                        stroke.clear()
                                    },
                                ) { change, _ -> change.consume(); stroke += change.position }
                            },
                    ) {
                        if (stroke.isNotEmpty()) {
                            // The mark as it will be, drawn on screen until it's added to the picture.
                            drawIntoCanvas { c ->
                                ImageEffects.drawMark(c.nativeCanvas, ImageEffects.Mark(pen, stroke.map { it.x to it.y }, ink, penPx))
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.55f), contentColor = Color.White,
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    Text("${b.width} × ${b.height}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).size(22.dp), strokeWidth = 2.dp, color = Color.White)
        }
    }

    @Composable
    fun Options() {
        val b = bitmap
        when (tool) {
            EditorTool.CROP -> {
                EditorChoiceRow(
                    listOf(0f to stringResource(R.string.editor_free), 1f to stringResource(R.string.editor_square), 4f / 3 to "4:3", 3f / 4 to "3:4", 16f / 9 to "16:9", 9f / 16 to "9:16", 4f / 5 to "4:5"),
                    aspect,
                    onSelect = { a ->
                        aspect = a
                        if (b != null) crop = if (a > 0) EditGeometry.aspectCrop(b.width, b.height, a) else Rect(0f, 0f, b.width.toFloat(), b.height.toFloat())
                    },
                )
                EditorActionRow {
                    EditorIconButton(Icons.AutoMirrored.Rounded.RotateLeft, stringResource(R.string.editor_turn_left)) { apply { ImageOps.rotate(it, -90f) } }
                    EditorIconButton(Icons.AutoMirrored.Rounded.RotateRight, stringResource(R.string.editor_turn_right)) { apply { ImageOps.rotate(it, 90f) } }
                    EditorIconButton(Icons.Rounded.Flip, stringResource(R.string.editor_flip_sideways)) { apply { ImageOps.flip(it, true) } }
                    EditorIconButton(Icons.Rounded.Flip, stringResource(R.string.editor_flip_upside_down), iconModifier = Modifier.rotate(90f)) { apply { ImageOps.flip(it, false) } }
                    Spacer(Modifier.weight(1f))
                    EditorButton(
                        stringResource(R.string.editor_crop),
                        enabled = b != null && crop != null && crop != Rect(0f, 0f, b.width.toFloat(), b.height.toFloat()) && !busy,
                        onClick = { crop?.let { r -> apply { ImageOps.crop(it, r) } } },
                    )
                }
            }
            EditorTool.ADJUST -> {
                EditorChoiceRow(listOf(0 to stringResource(R.string.editor_light), 1 to stringResource(R.string.editor_colour), 2 to stringResource(R.string.editor_tint)), adjustGroup, onSelect = { adjustGroup = it })
                when (adjustGroup) {
                    0 -> {
                        val bright = (look.brightness * 100).roundToInt()
                        val contrast = (look.contrast * 100).roundToInt()
                        EditorSlider(stringResource(R.string.editor_brightness), look.brightness, -0.5f..0.5f, if (bright > 0) "+$bright" else "$bright") { look = look.copy(brightness = it) }
                        EditorSlider(stringResource(R.string.editor_contrast), look.contrast, 0.5f..1.8f, "$contrast%") { look = look.copy(contrast = it) }
                    }
                    1 -> {
                        val saturation = (look.saturation * 100).roundToInt()
                        val warmth = (look.warmth * 100).roundToInt()
                        EditorSlider(stringResource(R.string.editor_saturation), look.saturation, 0f..2f, "$saturation%") { look = look.copy(saturation = it) }
                        EditorSlider(stringResource(R.string.editor_warmth), look.warmth, -1f..1f, if (warmth > 0) "+$warmth" else "$warmth") { look = look.copy(warmth = it) }
                    }
                    else -> EditorSlider(stringResource(R.string.editor_hue), look.hue, -180f..180f, "${look.hue.roundToInt()}°") { look = look.copy(hue = it) }
                }
                EditorActionRow {
                    EditorButton(stringResource(R.string.common_reset), enabled = look.changed, tonal = true, onClick = { look = Look() })
                    EditorButton(
                        stringResource(R.string.common_apply), enabled = look.changed && !busy, modifier = Modifier.weight(1f),
                        onClick = { val l = look; apply { l.apply(it) }; look = Look() },
                    )
                }
            }
            EditorTool.FILTERS -> {
                val thumb = remember(b) { b?.let { Bitmap.createScaledBitmap(it, 96, maxOf(1, 96 * it.height / it.width), true).asImageBitmap() } }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImageEffects.Preset.entries.forEach { p ->
                        val on = look.preset == p
                        Column(
                            Modifier.clip(RoundedCornerShape(14.dp)).clickable { if (!on) Haptics.select(); look = look.copy(preset = p) }
                                .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            thumb?.let { Image(it, stringResource(p.labelRes), Modifier.size(58.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ColorMatrix(p.matrix().array))) }
                            Text(stringResource(p.labelRes), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 3.dp), maxLines = 1)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = tap { apply { ImageEffects.sharpen(it, 0.8f) } }, label = { Text(stringResource(R.string.editor_sharpen)) }, leadingIcon = { Icon(Icons.Rounded.Deblur, null) })
                    AssistChip(onClick = tap { apply { ImageEffects.vignette(it, 0.55f) } }, label = { Text(stringResource(R.string.editor_vignette)) }, leadingIcon = { Icon(Icons.Rounded.Vignette, null) })
                    AssistChip(onClick = tap { apply { ImageEffects.grain(it, 0.35f) } }, label = { Text(stringResource(R.string.editor_film_grain)) }, leadingIcon = { Icon(Icons.Rounded.Grain, null) })
                    AssistChip(onClick = tap { apply { ImageOps.blur(it, android.graphics.Rect(0, 0, it.width, it.height), minOf(it.width, it.height) / 60f) } }, label = { Text(stringResource(R.string.editor_soften)) }, leadingIcon = { Icon(Icons.Rounded.BlurOn, null) })
                }
                EditorActionRow {
                    EditorButton(stringResource(R.string.common_reset), enabled = look.changed, tonal = true, onClick = { look = Look() })
                    EditorButton(
                        stringResource(R.string.common_apply), enabled = look.changed && !busy, modifier = Modifier.weight(1f),
                        onClick = { val l = look; apply { l.apply(it) }; look = Look() },
                    )
                }
            }
            EditorTool.DRAW -> {
                EditorChoiceRow(ImageEffects.Pen.entries.map { it to stringResource(it.labelRes) }, pen, onSelect = { pen = it })
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    INKS.forEach { c -> Swatch(Color(c), ink == c, stringResource(R.string.editor_colour), size = 34.dp) { ink = c } }
                }
                EditorSlider(if (pen == ImageEffects.Pen.TEXT) stringResource(R.string.editor_text_size) else stringResource(R.string.editor_thickness), penDp, 2f..24f, "${penDp.roundToInt()}") { penDp = it }
                EditorHint(if (pen == ImageEffects.Pen.TEXT) stringResource(R.string.editor_tap_text_start) else stringResource(R.string.editor_draw_hint))
            }
            EditorTool.BLUR -> {
                EditorChoiceRow(listOf(ImageOps.Hide.BLUR to stringResource(R.string.editor_blur), ImageOps.Hide.PIXELATE to stringResource(R.string.editor_pixelate), ImageOps.Hide.BLACK to stringResource(R.string.editor_black_out)), hideHow, onSelect = { hideHow = it })
                EditorChoiceRow(listOf(Shape.BRUSH to stringResource(R.string.editor_brush), Shape.BOX to stringResource(R.string.editor_box)), shape, onSelect = { shape = it })
                if (hideHow != ImageOps.Hide.BLACK) EditorSlider(stringResource(R.string.editor_strength), strength, 0f..1f, "${(strength * 100).roundToInt()}%") { strength = it }
                if (shape == Shape.BRUSH) EditorSlider(stringResource(R.string.editor_brush_size), brushDp, 12f..96f, "${brushDp.roundToInt()} dp") { brushDp = it }
                EditorHint(if (shape == Shape.BRUSH) stringResource(R.string.editor_paint_over_hint) else stringResource(R.string.editor_drag_box_hint))
            }
            EditorTool.SHAPE -> {
                EditorHint(stringResource(R.string.editor_shape_hint))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ImageEffects.Mask.entries.forEach { m ->
                        Column(
                            Modifier.clip(RoundedCornerShape(14.dp)).clickable { Haptics.tap(); apply { ImageEffects.cutToShape(it, m) } }.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val tint = MaterialTheme.colorScheme.primary
                            Canvas(Modifier.size(42.dp)) { drawIntoCanvas { c -> c.nativeCanvas.drawPath(ImageEffects.maskPath(m, size.minDimension), android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = tint.toArgb() }) } }
                            Text(stringResource(m.labelRes), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
            EditorTool.FRAME -> {
                var ratio by remember { mutableFloatStateOf(1f) }
                var fill by remember { mutableStateOf<Int?>(null) }
                EditorHint(stringResource(R.string.editor_frame_hint))
                EditorChoiceRow(listOf(1f to stringResource(R.string.editor_square), 4f / 5 to "4:5", 9f / 16 to stringResource(R.string.editor_story_ratio), 16f / 9 to "16:9", 3f / 2 to "3:2"), ratio, onSelect = { ratio = it })
                EditorChoiceRow(listOf<Pair<Int?, String>>(null to stringResource(R.string.editor_blurred), android.graphics.Color.WHITE to stringResource(R.string.editor_white), android.graphics.Color.BLACK to stringResource(R.string.editor_black)), fill, onSelect = { fill = it })
                EditorActionRow {
                    EditorButton(
                        stringResource(R.string.editor_add_frame), enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        onClick = { val r = ratio; val f = fill; apply { ImageEffects.frame(it, r, f) } },
                    )
                }
            }
            EditorTool.RESIZE -> if (b != null) {
                var w by remember(b) { mutableStateOf(b.width.toString()) }
                var h by remember(b) { mutableStateOf(b.height.toString()) }
                EditorChoiceRow(listOf(75 to "75%", 50 to "50%", 25 to "25%"), -1, onSelect = { pct ->
                    w = (b.width * pct / 100).toString(); h = (b.height * pct / 100).toString()
                })
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillTextField(w, { v -> w = v.filter(Char::isDigit).take(5); w.toIntOrNull()?.let { h = EditGeometry.scaledTo(b.width, b.height, width = it).second.toString() } }, stringResource(R.string.editor_width), Modifier.weight(1f), clearable = false, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    PillTextField(h, { v -> h = v.filter(Char::isDigit).take(5); h.toIntOrNull()?.let { w = EditGeometry.scaledTo(b.width, b.height, height = it).first.toString() } }, stringResource(R.string.editor_height), Modifier.weight(1f), clearable = false, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                val nw = w.toIntOrNull(); val nh = h.toIntOrNull()
                if (nw != null && nh != null && nw.toLong() * nh > 64_000_000L) EditorHint(stringResource(R.string.editor_resize_too_large))
                EditorActionRow {
                    EditorButton(
                        stringResource(R.string.editor_resize_to, w, h),
                        enabled = nw != null && nh != null && nw in 1..12000 && nh in 1..12000 && nw.toLong() * nh <= 64_000_000L && (nw != b.width || nh != b.height) && !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { apply { ImageOps.resize(it, nw!!, nh!!) } },
                    )
                }
            }
            EditorTool.METADATA -> {
                EditorActionRow {
                    Column(Modifier.weight(1f)) {
                        Text(
                            taken?.let(::formatTaken) ?: stringResource(R.string.editor_date_time_not_set),
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                editedMetadata.hasLocation -> "${formatCoordinate(editedMetadata.latitude!!, true)}, ${formatCoordinate(editedMetadata.longitude!!, false)}"
                                locationError != null -> stringResource(R.string.editor_check_location)
                                else -> stringResource(R.string.editor_location_not_set)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (locationError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    EditorButton(stringResource(R.string.editor_edit_details), tonal = true, onClick = { metadataOpen = true })
                }
                EditorHint(
                    if (metadataTouched) stringResource(R.string.editor_metadata_changes_hint)
                    else stringResource(R.string.editor_metadata_add_hint),
                )
            }
            EditorTool.MORE -> {
                val removeBackgroundLabel = stringResource(R.string.editor_remove_background)
                val tiles = listOf(
                    Triple(Icons.Rounded.AutoFixHigh, removeBackgroundLabel) { smart(removeBackgroundLabel) { Smart.removeBackground(it) } },
                    Triple(Icons.Rounded.TextFields, stringResource(R.string.editor_copy_text)) {
                        val pic = bitmap
                        if (pic != null && !busy) {
                            busy = true
                            scope.launch {
                                runCatching { Smart.readText(pic) }.onSuccess { readText = it }
                                    .onFailure { Toast.makeText(context, Smart.explain(context, it), Toast.LENGTH_LONG).show() }
                                busy = false
                            }
                        }
                    },
                    Triple(Icons.AutoMirrored.Rounded.BrandingWatermark, stringResource(R.string.editor_watermark)) { watermarking = true },
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    tiles.forEach { (icon, label, go) ->
                        Surface(onClick = tap(go), enabled = !busy, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f)) {
                            Column(Modifier.padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                                Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                EditorHint(stringResource(R.string.editor_more_hint))
            }
        }
    }

    val selectTool: (EditorTool) -> Unit = { picked ->
        tool = picked
        if (picked == EditorTool.METADATA) metadataOpen = true
    }
    val leave: () -> Unit = { if (dirty) confirmLeave = true else onClose() }
    BackHandler(onBack = leave)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        EditorTopBar(
            canUndo = undo.isNotEmpty() && !busy,
            canRedo = redo.isNotEmpty() && !busy,
            canCompare = (edits != null || look.changed) && !busy,
            comparing = comparing,
            saveEnabled = bitmap != null && !busy && metadataValid,
            onClose = leave,
            onUndo = ::undoEdit,
            onRedo = ::redoEdit,
            onCompareChange = { comparing = it },
            onSave = { saveSheet = true },
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val landscape = maxWidth > maxHeight
            val dockWidth = (maxWidth * 0.36f).coerceIn(240.dp, 320.dp)
            if (landscape) {
                Row(Modifier.fillMaxSize()) {
                    Preview(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(dockWidth).fillMaxHeight()) {
                        OptionsDock(Modifier.weight(1f).fillMaxWidth(), roundedTop = false) { Options() }
                        EditorToolRail(tool, onSelect = selectTool)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Preview(Modifier.weight(1f).fillMaxWidth())
                    OptionsDock(Modifier.fillMaxWidth().heightIn(max = DockMaxHeight)) { Options() }
                    EditorToolRail(tool, onSelect = selectTool)
                }
            }
        }
    }

    textAt?.let { at ->
        var text by remember(at) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { textAt = null },
            title = { Text(stringResource(R.string.editor_add_text)) },
            text = { PillTextField(text, { text = it }, stringResource(R.string.editor_text), singleLine = false, minLines = 2) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = tap {
                    val b = bitmap; textAt = null
                    if (b != null) { val size = penDp / 400f * maxOf(b.width, b.height) * 0.6f; val mark = ImageEffects.Mark(ImageEffects.Pen.TEXT, listOf(at), ink, size, text); apply { ImageEffects.draw(it, listOf(mark)) } }
                }) { Text(stringResource(R.string.common_add)) }
            },
            dismissButton = { TextButton(onClick = { textAt = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (watermarking) {
        var text by remember { mutableStateOf("") }
        var opacity by remember { mutableFloatStateOf(0.35f) }
        AlertDialog(
            onDismissRequest = { watermarking = false },
            title = { Text(stringResource(R.string.editor_watermark)) },
            text = {
                Column {
                    PillTextField(text, { text = it }, stringResource(R.string.editor_watermark_text_hint))
                    Text(stringResource(R.string.editor_see_through, (opacity * 100).toInt()), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                    Slider(opacity, sliding(0.1f..0.9f) { opacity = it }, valueRange = 0.1f..0.9f)
                }
            },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = tap { val t = text; val o = opacity; watermarking = false; apply { ImageEffects.watermark(it, t, o) } }) { Text(stringResource(R.string.common_add)) } },
            dismissButton = { TextButton(onClick = { watermarking = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    readText?.let { found ->
        AlertDialog(
            onDismissRequest = { readText = null },
            title = { Text(if (found.isBlank()) stringResource(R.string.editor_no_text_found) else stringResource(R.string.editor_text_in_picture)) },
            text = { if (found.isNotBlank()) SelectionContainer { Text(found, modifier = Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = {
                if (found.isNotBlank()) TextButton(onClick = tap {
                    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.editor_text), found))
                    Haptics.confirm(); readText = null
                }) { Text(stringResource(R.string.common_copy)) } else TextButton(onClick = { readText = null }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = { if (found.isNotBlank()) TextButton(onClick = { readText = null }) { Text(stringResource(R.string.common_close)) } },
        )
    }

    if (metadataOpen) {
        MetadataSheet(
            metadata = editedMetadata,
            latText = latText, lonText = lonText, caption = caption,
            locationError = locationError, copying = copying, message = metadataMessage, info = info, dirty = metadataTouched,
            onLat = { latText = it; metadataTouched = true },
            onLon = { lonText = it; metadataTouched = true },
            onCaption = { caption = it; metadataTouched = true },
            onPickDateTime = ::chooseDateTime,
            onClearDateTime = { taken = null; metadataTouched = true },
            onClearLocation = { latText = ""; lonText = ""; metadataTouched = true },
            onPickFile = { pickMetadataFile.launch(arrayOf("image/*", "video/*")) },
            onReset = {
                val m = originalMeta
                taken = m.taken
                latText = m.latitude?.let(::formatCoordinateInput).orEmpty()
                lonText = m.longitude?.let(::formatCoordinateInput).orEmpty()
                caption = m.caption.orEmpty()
                metadataTouched = false
                metadataMessage = null
            },
            onDone = { metadataOpen = false },
        )
    }

    if (saveSheet) bitmap?.let { b ->
        val l = look
        SaveImageSheet(
            source, b, adjust = { l.apply(it) }, metadata = editedMetadata, metadataTouched = metadataTouched,
            onDismiss = { saveSheet = false },
            onSaved = { saveSheet = false; cleanEdits = edits; cleanLook = look; cleanMetadata = editedMetadata },
        )
    }

    val orig = originalSize
    if (orig != null && maxOf(orig.first, orig.second) > 4096 && !downscaleWarned) {
        AlertDialog(
            onDismissRequest = { downscaleWarned = true },
            title = { Text(stringResource(R.string.editor_save_copy)) },
            text = { Text(stringResource(R.string.editor_downscaled_warning, orig.first, orig.second)) },
            confirmButton = { TextButton(onClick = tap { downscaleWarned = true }) { Text(stringResource(R.string.common_ok)) } },
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.editor_discard_changes_title)) },
            text = { Text(stringResource(R.string.editor_discard_changes_message, source.name)) },
            confirmButton = {
                TextButton(onClick = tap { confirmLeave = false; onClose() }) {
                    Text(stringResource(R.string.editor_discard_changes), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.editor_keep_editing)) } },
        )
    }
}

/** Which part of the crop frame a drag holds. */
private enum class Grab { NONE, TL, TR, BL, BR, L, R, T, B, MOVE }

private fun grabAt(s: Rect, o: Offset, reach: Float): Grab {
    fun near(x: Float, y: Float) = (Offset(x, y) - o).getDistance() < reach
    val inY = o.y in s.top..s.bottom; val inX = o.x in s.left..s.right
    return when {
        near(s.left, s.top) -> Grab.TL
        near(s.right, s.top) -> Grab.TR
        near(s.left, s.bottom) -> Grab.BL
        near(s.right, s.bottom) -> Grab.BR
        inY && abs(o.x - s.left) < reach -> Grab.L
        inY && abs(o.x - s.right) < reach -> Grab.R
        inX && abs(o.y - s.top) < reach -> Grab.T
        inX && abs(o.y - s.bottom) < reach -> Grab.B
        inX && inY -> Grab.MOVE
        else -> Grab.NONE
    }
}

/** The crop after dragging [grab] by [dx], [dy] image pixels, kept inside the picture and to [aspect] if set. */
private fun dragCrop(cur: Rect, grab: Grab, dx: Float, dy: Float, w: Int, h: Int, aspect: Float): Rect {
    val min = maxOf(w, h) / 20f
    var l = cur.left; var t = cur.top; var r = cur.right; var bt = cur.bottom
    when (grab) {
        Grab.TL -> { l += dx; t += dy }
        Grab.TR -> { r += dx; t += dy }
        Grab.BL -> { l += dx; bt += dy }
        Grab.BR -> { r += dx; bt += dy }
        Grab.L -> l += dx
        Grab.R -> r += dx
        Grab.T -> t += dy
        Grab.B -> bt += dy
        Grab.MOVE -> {
            val mx = dx.coerceIn(-l, w - r); val my = dy.coerceIn(-t, h - bt)
            l += mx; r += mx; t += my; bt += my
        }
        Grab.NONE -> return cur
    }
    l = l.coerceIn(0f, r - min); t = t.coerceIn(0f, bt - min)
    r = r.coerceIn(l + min, w.toFloat()); bt = bt.coerceIn(t + min, h.toFloat())
    if (aspect > 0 && grab != Grab.MOVE) {
        // Keep the chosen shape: sides that moved sideways set the height, the rest set the width.
        if (grab == Grab.T || grab == Grab.B) {
            val nw = ((bt - t) * aspect).coerceAtMost(w.toFloat())
            val cx = (l + r) / 2
            l = (cx - nw / 2).coerceIn(0f, w - nw); r = l + nw
        } else {
            val nh = (r - l) / aspect
            if (grab == Grab.TL || grab == Grab.TR) t = (bt - nh).coerceAtLeast(0f) else if (grab == Grab.L || grab == Grab.R) {
                val cy = (t + bt) / 2; t = (cy - nh / 2).coerceIn(0f, (h - nh).coerceAtLeast(0f))
            }
            bt = (t + nh).coerceAtMost(h.toFloat())
            if (abs((r - l) / (bt - t) - aspect) > 0.01f) { val nw = (bt - t) * aspect; if (grab == Grab.TL || grab == Grab.BL || grab == Grab.L) l = r - nw else r = l + nw }
        }
    }
    return Rect(l, t, r, bt)
}
