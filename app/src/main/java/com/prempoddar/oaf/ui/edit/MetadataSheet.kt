package com.prempoddar.oaf.ui.edit

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditAttributes
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.edit.ImageEffects
import com.prempoddar.oaf.edit.ImageMetadata
import com.prempoddar.oaf.edit.ImageOps
import com.prempoddar.oaf.edit.applyMetadata
import com.prempoddar.oaf.edit.copyDetails
import com.prempoddar.oaf.edit.formatCoordinate
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.CardGroup
import com.prempoddar.oaf.ui.design.CardSection
import com.prempoddar.oaf.ui.design.OutlinedBigButton
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.SegmentedBar
import com.prempoddar.oaf.ui.design.SheetActions
import com.prempoddar.oaf.ui.design.SheetHeader
import com.prempoddar.oaf.ui.design.SheetLabel
import com.prempoddar.oaf.ui.design.ToggleCard
import com.prempoddar.oaf.ui.design.TonalBigButton
import com.prempoddar.oaf.ui.design.ToolSheet
import com.prempoddar.oaf.ui.design.sliding
import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * A date and time as people read it, in the app's current language. Going through
 * [java.text.DateFormat] keeps the calendar whole: a pattern formatter in Persian put
 * Jalali month names on Gregorian dates, and a cached one kept the start-up language.
 */
fun formatTaken(dt: LocalDateTime): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, Locale.getDefault())
        .format(Date.from(dt.atZone(ZoneId.systemDefault()).toInstant()))

/** Date, time, location, caption and the read-only file facts, in one task sheet. */
@Composable
fun MetadataSheet(
    metadata: ImageMetadata,
    latText: String,
    lonText: String,
    caption: String,
    locationError: String?,
    copying: Boolean,
    message: String?,
    info: List<Pair<String, String>>,
    dirty: Boolean,
    onLat: (String) -> Unit,
    onLon: (String) -> Unit,
    onCaption: (String) -> Unit,
    onPickDateTime: () -> Unit,
    onClearDateTime: () -> Unit,
    onClearLocation: () -> Unit,
    onPickFile: () -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
) {
    val s = MaterialTheme.colorScheme
    ToolSheet(onDone) {
        SheetHeader(Icons.Rounded.EditAttributes, stringResource(R.string.common_details), stringResource(R.string.editor_details_subtitle))
        SheetLabel(stringResource(R.string.editor_date_and_time))
        CardGroup {
            CardSection {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CalendarMonth, null, tint = s.primary, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(stringResource(R.string.editor_taken), style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant)
                        Text(
                            metadata.taken?.let(::formatTaken) ?: stringResource(R.string.editor_not_set),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (metadata.taken != null) s.onSurface else s.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = tap(onPickDateTime)) { Text(if (metadata.taken == null) stringResource(R.string.editor_set) else stringResource(R.string.editor_change)) }
                    if (metadata.taken != null) IconButton(onClick = tap(onClearDateTime)) { Icon(Icons.Rounded.Close, stringResource(R.string.editor_clear_date_time)) }
                }
            }
        }
        SheetLabel(stringResource(R.string.editor_location))
        CardGroup {
            CardSection {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillTextField(
                        latText, onLat, stringResource(R.string.editor_latitude), Modifier.weight(1f), isError = locationError != null,
                        clearable = latText.isNotEmpty(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    PillTextField(
                        lonText, onLon, stringResource(R.string.editor_longitude), Modifier.weight(1f), isError = locationError != null,
                        clearable = lonText.isNotEmpty(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                }
                if (locationError != null) {
                    Text(locationError, style = MaterialTheme.typography.bodySmall, color = s.error)
                } else {
                    val lat = metadata.latitude
                    val lon = metadata.longitude
                    Text(
                        if (lat != null && lon != null) "${formatCoordinate(lat, true)}, ${formatCoordinate(lon, false)}"
                        else stringResource(R.string.editor_decimal_degrees),
                        style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                    )
                }
                if (latText.isNotEmpty() || lonText.isNotEmpty()) {
                    TextButton(onClick = tap(onClearLocation), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(stringResource(R.string.editor_clear_location))
                    }
                }
            }
        }
        SheetLabel(stringResource(R.string.editor_caption))
        PillTextField(
            caption, onCaption, stringResource(R.string.editor_caption), singleLine = false, minLines = 2,
            supporting = stringResource(R.string.editor_caption_supporting),
        )
        SheetLabel(stringResource(R.string.editor_copy_from_file))
        TonalBigButton(
            if (copying) stringResource(R.string.editor_reading_file) else stringResource(R.string.editor_copy_details_from_file),
            onPickFile, icon = Icons.Rounded.ContentCopy, enabled = !copying,
        )
        if (message != null) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        }
        Text(
            stringResource(R.string.editor_copy_details_note),
            style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp),
        )
        SheetLabel(stringResource(R.string.editor_file))
        CardGroup {
            CardSection {
                info.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(
                            value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.4f),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedBigButton(stringResource(R.string.common_reset), onReset, Modifier.weight(1f), enabled = dirty)
            BigButton(stringResource(R.string.common_done), onDone, Modifier.weight(1.6f), icon = Icons.Rounded.Check)
        }
    }
}

/** Format, quality, details toggle and save. The copy always gets the edited metadata. */
@Composable
fun SaveImageSheet(
    source: DocSource,
    bitmap: Bitmap,
    adjust: (Bitmap) -> Bitmap,
    metadata: ImageMetadata,
    metadataTouched: Boolean,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val original = source.name.substringAfterLast('.', "").lowercase()
    var format by remember { mutableStateOf(when (original) { "png" -> ImageOps.Format.PNG; "webp" -> ImageOps.Format.WEBP; else -> ImageOps.Format.JPEG }) }
    var quality by remember { mutableFloatStateOf(90f) }
    var limitKb by remember { mutableIntStateOf(0) }
    var keepDetails by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<java.io.File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    if (saving || saved != null || error != null) {
        ExportDialog(null, saved, error, onCancel = {}, onDone = { if (saved != null) onSaved() else onDismiss() })
        return
    }
    ToolSheet(onDismiss) {
        SheetHeader(Icons.Rounded.Save, stringResource(R.string.editor_save_copy), stringResource(R.string.editor_save_copy_subtitle))
        SheetLabel(stringResource(R.string.editor_format))
        SegmentedBar(ImageOps.Format.entries.map { it to it.label }, format) { format = it }
        Text(
            when (format) {
                ImageOps.Format.PNG -> stringResource(R.string.editor_png_note)
                ImageOps.Format.JPEG -> stringResource(R.string.editor_jpeg_note)
                ImageOps.Format.WEBP -> stringResource(R.string.editor_webp_note)
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        if (format.lossy) {
            SheetLabel(stringResource(R.string.editor_largest_file_size))
            SegmentedBar(
                listOf(0 to stringResource(R.string.editor_any), 200 to "200 KB", 500 to "500 KB", 1024 to "1 MB", 2048 to "2 MB"),
                limitKb, onPick = { limitKb = it },
            )
            if (limitKb == 0) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_quality), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text("${quality.toInt()}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Slider(quality, sliding(40f..100f) { quality = it }, valueRange = 40f..100f, modifier = Modifier.fillMaxWidth())
            } else {
                Text(
                    stringResource(R.string.editor_highest_quality_fits),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
        SheetLabel(stringResource(R.string.common_details))
        CardGroup {
            ToggleCard(Icons.Rounded.Info, stringResource(R.string.editor_keep_original_details), stringResource(R.string.editor_keep_original_details_desc), keepDetails) { keepDetails = it }
        }
        Text(
            if (metadataTouched) stringResource(R.string.editor_edited_details_saved)
            else stringResource(R.string.editor_reencode_drops_details),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        SheetActions(stringResource(R.string.common_save), Icons.Rounded.Check, true, onCancel = onDismiss) {
            saving = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val final = adjust(bitmap)
                        val out = outputFor(source, format.ext)
                        try {
                            if (limitKb > 0 && format.lossy) out.writeBytes(ImageEffects.encodeWithin(final, format, limitKb * 1024L).first)
                            else out.outputStream().use { ImageOps.encode(final, format, quality.toInt(), it) }
                            // Re-encoding drops the original's details; put back the ones asked for.
                            // Asked-for details failing to copy fails the save, not silently.
                            if (keepDetails) copyDetails(context, source, out)
                            // Edited details must land in the copy; a failure here fails the save.
                            if (metadataTouched) applyMetadata(out, metadata)
                            out
                        } catch (t: Throwable) {
                            out.delete()
                            throw t
                        }
                    }
                }
                saving = false
                result.onSuccess { saved = it; AppGraph.clipboard.changed() }.onFailure { error = it.message ?: context.getString(R.string.editor_couldnt_save_picture) }
            }
        }
    }
}
