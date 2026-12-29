package com.prempoddar.oaf.ui.edit

import androidx.compose.foundation.lazy.items
import com.prempoddar.oaf.ui.design.CardSection
import com.prempoddar.oaf.ui.design.CardGroup
import com.prempoddar.oaf.ui.design.SegmentedBar
import com.prempoddar.oaf.ui.design.OptionGrid
import com.prempoddar.oaf.ui.design.SheetLabel
import com.prempoddar.oaf.ui.design.IconTile
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.edit.ImageEffects
import com.prempoddar.oaf.edit.ImageOps
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.ChoiceChips
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.SectionLabel
import com.prempoddar.oaf.ui.design.TonalBigButton
import com.prempoddar.oaf.ui.design.sliding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Many pictures at once: made smaller, converted, or kept under a file size, each saved as a copy;
 * or joined into one long picture, side by side or one under another. Copies go to Pictures/OAF.
 */
@Composable
fun BatchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var mode by rememberSaveable { mutableStateOf("each") }
    var maxSide by rememberSaveable { mutableIntStateOf(0) }
    var format by rememberSaveable { mutableStateOf(ImageOps.Format.JPEG) }
    var quality by rememberSaveable { mutableFloatStateOf(85f) }
    var limitKb by rememberSaveable { mutableIntStateOf(0) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(200)) { if (it.isNotEmpty()) { picked = it; result = null } }

    fun load(uri: Uri, maxSide: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(info.size.width, info.size.height)
        val limit = if (maxSide > 0) maxSide else 4096
        if (longest > limit) d.setTargetSize(info.size.width * limit / longest, info.size.height * limit / longest)
    }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }

    /** An image's oriented size, read without keeping the pixels. */
    fun bounds(uri: Uri, maxSide: Int): Pair<Int, Int> {
        var size = 0 to 0
        val tiny = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            size = info.size.width to info.size.height
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSize(1, 1)
        }
        tiny.recycle()
        val longest = maxOf(size.first, size.second)
        val limit = if (maxSide > 0) maxSide else 4096
        return if (longest > limit) {
            maxOf(1, (size.first.toLong() * limit / longest).toInt()) to maxOf(1, (size.second.toLong() * limit / longest).toInt())
        } else size
    }

    /** One picture, decoded straight to the size it takes in the joined picture. */
    fun loadAt(uri: Uri, width: Int, height: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSize(width, height)
        }

    fun save(b: Bitmap, name: String, format: ImageOps.Format, quality: Float, limitKb: Int) {
        val bytes = if (limitKb > 0 && format.lossy) ImageEffects.encodeWithin(b, format, limitKb * 1024L).first
        else java.io.ByteArrayOutputStream().also { ImageOps.encode(b, format, quality.toInt(), it) }.toByteArray()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.${format.ext}")
            put(MediaStore.Images.Media.MIME_TYPE, when (format) { ImageOps.Format.JPEG -> "image/jpeg"; ImageOps.Format.PNG -> "image/png"; ImageOps.Format.WEBP -> "image/webp" })
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/OAF")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error(context.getString(R.string.editor_couldnt_make_file))
        try {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        } catch (t: Throwable) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw t
        }
    }

    suspend fun join(list: List<Uri>, mode: String, maxSide: Int, format: ImageOps.Format, quality: Float, limitKb: Int) {
        val plan = ImageEffects.joinPlan(list.map { bounds(it, maxSide) }, across = mode == "across", gap = 0)
        if (plan.pixels > 50_000_000L) error(context.getString(R.string.editor_join_too_many))
        val out = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.WHITE)
            list.forEachIndexed { i, uri ->
                val cell = plan.cells[i]
                val bmp = loadAt(uri, cell.width, cell.height)
                try {
                    canvas.drawBitmap(bmp, cell.left.toFloat(), cell.top.toFloat(), null)
                } finally {
                    bmp.recycle()
                }
                withContext(Dispatchers.Main) { progress = i + 1 to list.size }
            }
            save(out, context.getString(R.string.editor_joined_file_name, list.size), format, quality, limitKb)
        } finally {
            out.recycle()
        }
    }

    fun nameOf(uri: Uri) = com.prempoddar.oaf.io.DocSource.fromUri(context, uri).name.substringBeforeLast('.')

    fun run() = scope.launch {
        if (progress != null) return@launch
        // Snapshot every setting now; changing them mid-run must not affect this run.
        val list = picked
        val modeSnap = mode; val maxSideSnap = maxSide; val formatSnap = format
        val qualitySnap = quality; val limitSnap = limitKb
        progress = 0 to list.size
        val outcome = withContext(Dispatchers.IO) {
            runCatching {
                if (modeSnap == "each") {
                    var done = 0; var failed = 0
                    list.forEach { uri ->
                        runCatching { save(load(uri, maxSideSnap), context.getString(R.string.editor_edited_file_name, nameOf(uri)), formatSnap, qualitySnap, limitSnap) }.onFailure { failed++ }
                        done++; withContext(Dispatchers.Main) { progress = done to list.size }
                    }
                    if (failed > 0) context.getString(R.string.editor_batch_saved_with_failures, done - failed, list.size, failed)
                        else context.getString(R.string.editor_batch_saved, done - failed, list.size)
                } else {
                    join(list, modeSnap, maxSideSnap, formatSnap, qualitySnap, limitSnap)
                    context.getString(R.string.editor_batch_joined, list.size)
                }
            }
        }
        progress = null
        outcome.onSuccess { Haptics.confirm(); result = it }.onFailure { Haptics.reject(); result = it.message ?: context.getString(R.string.editor_something_wrong) }
    }

    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val total by androidx.compose.runtime.produceState(0L, picked) {
        value = withContext(Dispatchers.IO) { picked.sumOf { u -> runCatching { com.prempoddar.oaf.io.DocSource.fromUri(context, u).size.coerceAtLeast(0) }.getOrDefault(0L) } }
    }
    ExpressiveScaffold(
        stringResource(R.string.editor_batch_title), onBack = onBack,
        bottomBar = {
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    BigButton(
                        when { picked.isEmpty() -> stringResource(R.string.editor_choose_pictures_first); mode == "each" -> pluralStringResource(R.plurals.editor_save_copies, picked.size, picked.size); else -> pluralStringResource(R.plurals.editor_join_pictures, picked.size, picked.size) },
                        onClick = { run() }, icon = if (mode == "each") Icons.Rounded.Collections else Icons.Rounded.ViewAgenda,
                        enabled = picked.isNotEmpty() && progress == null && (mode == "each" || picked.size > 1),
                    )
                }
            }
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                if (picked.isEmpty()) {
                    androidx.compose.material3.Surface(onClick = { Haptics.tap(); choose() }, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            IconTile(Icons.Rounded.AddPhotoAlternate, size = 72.dp, container = MaterialTheme.colorScheme.primary, tint = MaterialTheme.colorScheme.onPrimary)
                            Text(stringResource(R.string.editor_choose_pictures), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 14.dp))
                            Text(stringResource(R.string.editor_batch_intro), style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                } else {
                    androidx.compose.material3.Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(vertical = 14.dp)) {
                            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(pluralStringResource(R.plurals.editor_picture_count, picked.size, picked.size), style = MaterialTheme.typography.titleLarge)
                                    if (total > 0) Text(stringResource(R.string.editor_together, com.prempoddar.oaf.ui.browser.humanSize(total)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                androidx.compose.material3.FilledTonalButton(onClick = { Haptics.tap(); choose() }) { Text(stringResource(R.string.editor_change)) }
                            }
                            androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                                items(picked.size) { i -> Thumb(picked[i]) }
                            }
                        }
                    }
                }
            }
            item {
                SheetLabel(stringResource(R.string.editor_what_to_do))
                Spacer(Modifier.height(8.dp))
                OptionGrid(listOf("each", "down", "across"), mode, columns = 3, onPick = { mode = it }) { m ->
                    when (m) {
                        "each" -> Triple(Icons.Rounded.Collections, context.getString(R.string.editor_mode_copies), context.getString(R.string.editor_mode_copies_desc))
                        "down" -> Triple(Icons.Rounded.ViewAgenda, context.getString(R.string.editor_mode_stack), context.getString(R.string.editor_mode_stack_desc))
                        else -> Triple(Icons.Rounded.ViewColumn, context.getString(R.string.editor_mode_across), context.getString(R.string.editor_mode_across_desc))
                    }
                }
            }
            item {
                SheetLabel(stringResource(R.string.common_size))
                Spacer(Modifier.height(8.dp))
                SegmentedBar(listOf(0 to stringResource(R.string.editor_same), 4096 to "4096", 2048 to "2048", 1080 to "1080", 720 to "720"), maxSide) { maxSide = it }
                Text(if (maxSide == 0) stringResource(R.string.editor_size_keep) else stringResource(R.string.editor_size_longest, maxSide), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
            }
            item {
                SheetLabel(stringResource(R.string.editor_save_as))
                Spacer(Modifier.height(8.dp))
                OptionGrid(ImageOps.Format.entries.toList(), format, columns = 3, onPick = { format = it }) { f ->
                    when (f) {
                        ImageOps.Format.JPEG -> Triple(Icons.Rounded.Photo, "JPEG", context.getString(R.string.editor_jpeg_desc))
                        ImageOps.Format.PNG -> Triple(Icons.Rounded.Gradient, "PNG", context.getString(R.string.editor_png_desc))
                        ImageOps.Format.WEBP -> Triple(Icons.Rounded.Bolt, "WebP", context.getString(R.string.editor_webp_desc))
                    }
                }
            }
            if (format.lossy) item {
                SheetLabel(stringResource(R.string.editor_file_size))
                Spacer(Modifier.height(8.dp))
                SegmentedBar(listOf(0 to stringResource(R.string.editor_any), 100 to "100 KB", 300 to "300 KB", 500 to "500 KB", 1024 to "1 MB"), limitKb) { limitKb = it }
                if (limitKb == 0) { Spacer(Modifier.height(10.dp)); CardGroup {
                    CardSection {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.editor_quality), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text("${quality.toInt()}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(quality, sliding(40f..100f) { quality = it }, valueRange = 40f..100f)
                    }
                } } else Text(stringResource(R.string.editor_batch_limit, if (limitKb >= 1024) "${limitKb / 1024} MB" else "$limitKb KB"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
            }
            item {
                androidx.compose.material3.Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LocationOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.editor_batch_location_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
            if (progress != null || result != null) item {
                androidx.compose.material3.Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        progress?.let { (done, total) ->
                            Text(stringResource(R.string.editor_working_on, done, total), style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress = { if (total == 0) 0f else done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                        }
                        result?.let {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                                Text(it, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A small square preview of a chosen picture. */
@Composable
private fun Thumb(uri: Uri) {
    val context = LocalContext.current
    val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { context.contentResolver.loadThumbnail(uri, android.util.Size(240, 240), null).asImageBitmap() }.getOrNull() }
    }
    androidx.compose.foundation.layout.Box(Modifier.size(76.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        bmp?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}
