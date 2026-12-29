package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R

import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.FolderZip
import com.prempoddar.oaf.ui.design.tap
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Lock
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.archive.Archives
import com.prempoddar.oaf.archive.Compressor
import com.prempoddar.oaf.files.Bin
import com.prempoddar.oaf.files.ClipMode
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.ui.design.Haptics
import java.io.File

fun fileUri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)

private fun mimeOf(f: File) = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"

fun share(context: Context, file: File) = shareAll(context, listOf(file))

fun shareAll(context: Context, files: List<File>) {
    val plain = files.filter { it.isFile }
    if (plain.isEmpty()) {
        Toast.makeText(context, R.string.browser_folders_cant_share, Toast.LENGTH_SHORT).show()
        return
    }
    val uris = ArrayList(plain.map { fileUri(context, it) })
    val mimes = plain.map(::mimeOf).distinct()
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).setType(mimes.first()).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).setType(if (mimes.size == 1) mimes.first() else "*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Without ClipData some receivers get the intent but not the read grant for the files.
    intent.clipData = android.content.ClipData.newUri(context.contentResolver, plain.first().name, uris.first()).apply {
        uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
    }
    context.startActivity(Intent.createChooser(intent, if (plain.size == 1) context.getString(R.string.browser_share_name, plain.first().name) else context.resources.getQuantityString(R.plurals.browser_share_files_count, plain.size, plain.size)))
}

fun openWith(context: Context, file: File) {
    val uri = fileUri(context, file)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri)
    try {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.browser_open_with_name, file.name)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.browser_no_app_can_open, Toast.LENGTH_SHORT).show()
    }
}

private fun isArchive(f: File) = f.isFile && kindOf(f).family == FileKind.Family.ARCHIVE

fun toast(context: Context): (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }

fun compress(context: Context, items: List<File>, options: Compressor.Options): Boolean {
    val dir = items.first().parentFile ?: return false
    return AppGraph.clipboard.run(context.getString(R.string.browser_compressing_job), toast(context), context = context) { Compressor.compress(items, dir, options) }
}

/**
 * Deletes a tree without following symbolic links: a link to a folder is removed itself,
 * never emptied through. (File.deleteRecursively walks into the link's target.)
 */
fun deleteTreeNoFollow(file: File): Boolean {
    if (java.nio.file.Files.isSymbolicLink(file.toPath()) || !file.isDirectory) return file.delete()
    var ok = true
    file.listFiles()?.forEach { if (!deleteTreeNoFollow(it)) ok = false }
    return file.delete() && ok
}

/** Extracts beside the archive; a locked archive calls [onLocked] (wrong = the password failed)
 *  instead of [onFinished], so the caller can keep its state alive for the password prompt. */
fun extract(context: Context, archive: File, password: String? = null, onLocked: (Boolean) -> Unit = {}, onFinished: () -> Unit = {}): Boolean {
    val wasLocked = java.util.concurrent.atomic.AtomicBoolean(false)
    return AppGraph.clipboard.run(
        context.getString(R.string.browser_extracting_job), toast(context),
        onDone = { if (!wasLocked.get()) onFinished() }, context = context,
    ) {
        val head = archive.inputStream().use { s -> ByteArray(512).also { s.read(it) } }
        val type = Archives.typeOf(archive.name, head) ?: throw java.io.IOException(context.getString(R.string.browser_archive_cant_extract))
        val stem = archive.name.substringBefore(".tar.").substringBeforeLast('.')
        try {
            Archives.list(archive, type, password)
        } catch (e: Archives.PasswordNeeded) {
            wasLocked.set(true)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onLocked(e.wrong) }
            return@run
        }
        val dir = FileOps.freeName(archive.parentFile!!, stem).apply { mkdirs() }
        try { Archives.extractAll(archive, type, dir, password = password) } catch (e: Exception) { deleteTreeNoFollow(dir); throw e }
    }
}

/** A short list of names for a delete prompt: "a.txt", "a.txt and b.pdf", "a.txt, b.pdf and 2 more". */
@Composable
private fun namesSummary(names: List<String>): String = when {
    names.isEmpty() -> stringResource(R.string.browser_this_item)
    names.size == 1 -> stringResource(R.string.browser_quoted_name, names[0])
    names.size == 2 -> stringResource(R.string.browser_names_two, names[0], names[1])
    else -> stringResource(R.string.browser_names_more, names[0], names[1], names.size - 2)
}

/** Asks what to do with the selected items: bin, forever, or nothing. */
@Composable
fun DeleteDialog(names: List<String>, onDismiss: () -> Unit, onMoveToBin: () -> Unit, onDeleteForever: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val count = names.size
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = s.surfaceContainerHigh, tonalElevation = 6.dp) {
            Column(Modifier.padding(24.dp)) {
                Box(
                    Modifier.size(52.dp).background(s.errorContainer, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.DeleteForever, null, tint = s.onErrorContainer, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    if (count == 1) stringResource(R.string.browser_delete_this_item) else pluralStringResource(R.plurals.browser_delete_items_count, count, count),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(namesSummary(names), style = MaterialTheme.typography.bodyMedium, color = s.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (count == 1) stringResource(R.string.browser_delete_dialog_note_one) else stringResource(R.string.browser_delete_dialog_note_many),
                    style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant,
                )
                Spacer(Modifier.height(22.dp))
                Button(onClick = tap(onMoveToBin), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Text(stringResource(R.string.browser_move_to_bin))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { Haptics.reject(); onDeleteForever() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = s.error),
                    border = BorderStroke(1.dp, s.error.copy(alpha = 0.45f)),
                ) { Text(stringResource(R.string.browser_delete_forever)) }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = tap(onDismiss), modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.common_cancel), color = s.onSurfaceVariant)
                }
            }
        }
    }
}

/** The second ask before something is deleted for good. */
@Composable
fun DeleteForeverDialog(names: List<String>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.browser_delete_forever_title)) },
        text = { Text(stringResource(R.string.browser_delete_forever_message, namesSummary(names))) },
        confirmButton = {
            TextButton(
                onClick = { Haptics.reject(); onConfirm() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.browser_delete_forever)) }
        },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** What can be done with the selected items. [onMore] items appear in the overflow menu. */
@Composable
fun SelectionBar(
    selected: List<File>,
    onDone: () -> Unit,
    onRename: (File) -> Unit,
    onBatchRename: (List<File>) -> Unit,
    onDetails: (File) -> Unit,
    onMessage: ((String, (() -> Unit)?) -> Unit)? = null,
    extra: @Composable (closeMenu: () -> Unit) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings by AppGraph.prefs.settings.collectAsStateWithLifecycle(null)
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var confirmForever by remember { mutableStateOf<List<File>?>(null) }
    var compressing by remember { mutableStateOf<List<File>?>(null) }
    var locked by remember { mutableStateOf<Pair<File, Boolean>?>(null) }
    val one = selected.singleOrNull()
    val picker = com.prempoddar.oaf.pick.LocalPicker.current
    if (picker != null) {
        // Choosing for another app: the only thing to do with a selection is send it.
        androidx.compose.runtime.DisposableEffect(Unit) { picker.selecting = true; onDispose { picker.selecting = false } }
        val ok = selected.filter { it.isFile && picker.accepts(it) }
        Surface(color = MaterialTheme.colorScheme.primaryContainer, tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = tap(onDone)) { Text(stringResource(R.string.browser_clear_action)) }
                Text(
                    if (ok.size == selected.size) pluralStringResource(R.plurals.browser_chosen_count, ok.size, ok.size) else stringResource(R.string.browser_can_be_sent, ok.size, selected.size),
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Button(enabled = ok.isNotEmpty() && (picker.multiple || ok.size == 1), onClick = { picker.send(ok) }) {
                    Text(if (picker.multiple) stringResource(R.string.browser_send_count, ok.size) else stringResource(R.string.browser_send_action))
                }
            }
        }
        return
    }
    fun say(message: String, undo: (() -> Unit)? = null) {
        val tell = onMessage
        if (tell != null) tell(message, undo) else Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    fun moveToBin() {
        val items = selected.toList()
        val moved = mutableListOf<Bin.Item>()
        val started = AppGraph.clipboard.run(context.getString(R.string.browser_moving_to_bin_job), toast(context), context = context, onDone = {
            val restored = moved.toList()
            say(if (restored.size == 1) context.getString(R.string.browser_moved_to_bin) else context.resources.getQuantityString(R.plurals.browser_items_moved_to_bin, restored.size, restored.size)) {
                AppGraph.clipboard.run(context.getString(R.string.browser_restoring_job), toast(context), context = context) {
                    restored.forEach { AppGraph.bin.restore(it) }
                }
            }
        }) {
            items.forEach { moved += AppGraph.bin.delete(it) }
        }
        if (started) onDone()
    }
    fun deleteForever(items: List<File>) {
        val started = AppGraph.clipboard.run(context.getString(R.string.browser_deleting_job), toast(context), context = context, onDone = {
            say(if (items.size == 1) context.getString(R.string.browser_deleted_permanently) else context.resources.getQuantityString(R.plurals.browser_items_deleted_permanently, items.size, items.size))
        }) {
            val failed = items.firstOrNull { !deleteTreeNoFollow(it) }
            if (failed != null) error(context.getString(R.string.browser_couldnt_delete_name, failed.name))
        }
        if (started) onDone()
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
            Action(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy)) { AppGraph.clipboard.copy(selected.toList()); onDone() }
            Action(Icons.Rounded.ContentCut, stringResource(R.string.browser_cut_action)) { AppGraph.clipboard.cut(selected.toList()); onDone() }
            Action(Icons.Rounded.Share, stringResource(R.string.common_share)) { shareAll(context, selected.toList()) }
            Action(Icons.Rounded.Delete, stringResource(R.string.common_delete)) { if (settings?.confirmDelete != false) confirm = true else moveToBin() }
            androidx.compose.foundation.layout.Box {
                Action(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) { menu = true }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (one != null) DropdownMenuItem(text = { Text(stringResource(R.string.common_rename)) }, onClick = tap { menu = false; onRename(one) })
                    if (selected.size > 1) DropdownMenuItem(text = { Text(stringResource(R.string.browser_rename_all)) }, onClick = tap { menu = false; onBatchRename(selected.toList()) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.browser_compress_action)) }, onClick = tap { menu = false; compressing = selected.toList() })
                    if (one != null && isArchive(one)) DropdownMenuItem(text = { Text(stringResource(R.string.browser_extract_here)) }, onClick = tap {
                        menu = false
                        // Not onDone() yet: clearing the selection disposes this bar and the
                        // password prompt state with it, so a locked archive did nothing.
                        extract(context, one, onLocked = { wrong -> locked = one to wrong }, onFinished = { onDone() })
                    })
                    if (one != null && one.isFile) DropdownMenuItem(text = { Text(stringResource(R.string.browser_open_with)) }, onClick = tap { menu = false; openWith(context, one) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.browser_copy_pathname)) }, onClick = tap {
                        menu = false
                        val text = selected.joinToString("\n") { it.absolutePath }
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.browser_path_label), text))
                        android.widget.Toast.makeText(context, if (selected.size == 1) context.getString(R.string.browser_path_copied) else context.resources.getQuantityString(R.plurals.browser_paths_copied, selected.size, selected.size), android.widget.Toast.LENGTH_SHORT).show()
                    })
                    if (one != null) DropdownMenuItem(text = { Text(stringResource(R.string.common_details)) }, onClick = tap { menu = false; onDetails(one) })
                    extra { menu = false }
                }
            }
        }
    }
    if (confirm) DeleteDialog(
        selected.map { it.name },
        onDismiss = { confirm = false },
        onMoveToBin = { confirm = false; moveToBin() },
        onDeleteForever = { confirm = false; confirmForever = selected.toList() },
    )
    confirmForever?.let { items ->
        DeleteForeverDialog(
            names = items.map { it.name },
            onDismiss = { confirmForever = null },
            onConfirm = { confirmForever = null; deleteForever(items) },
        )
    }
    compressing?.let { items ->
        CompressDialog(items, onDismiss = { compressing = null }) { options -> compressing = null; if (compress(context, items, options)) onDone() }
    }
    locked?.let { (file, wrong) ->
        PasswordDialog(file.name, wrong, onDismiss = { locked = null }) { pw ->
            locked = null
            extract(context, file, pw, onLocked = { w -> locked = file to w }, onFinished = { onDone() })
        }
    }
}

@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = tap(onClick)) { Icon(icon, label) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shown while a clip waits to be pasted, and while any file job runs. */
@Composable
fun ClipAndJobBar(pasteInto: File?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clip by AppGraph.clipboard.clip.collectAsStateWithLifecycle()
    val job by AppGraph.clipboard.job.collectAsStateWithLifecycle()
    val question by AppGraph.clipboard.question.collectAsStateWithLifecycle()
    question?.let { ConflictDialog(it) }
    val j = job
    val c = clip
    if (j == null && c == null) return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shape = MaterialTheme.shapes.extraLarge, tonalElevation = 4.dp, shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)) {
            if (j != null) {
                val p = j.progress
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(j.label + "…", style = MaterialTheme.typography.titleSmall)
                        if (p != null && p.total > 0) Text(if (p.current.isNotEmpty()) stringResource(R.string.browser_job_progress_current, humanSize(p.done), humanSize(p.total), p.current) else stringResource(R.string.browser_job_progress, humanSize(p.done), humanSize(p.total)), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = tap { AppGraph.clipboard.cancel() }) { Text(stringResource(R.string.common_cancel)) }
                }
                if (p != null && p.total > 0) LinearProgressIndicator(progress = { (p.done.toFloat() / p.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp))
            } else if (c != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (c.mode == ClipMode.CUT) Icons.Rounded.ContentCut else Icons.Rounded.ContentCopy, null)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (c.mode == ClipMode.CUT) pluralStringResource(R.plurals.browser_items_to_move, c.files.size, c.files.size) else pluralStringResource(R.plurals.browser_items_to_copy, c.files.size, c.files.size),
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = tap { AppGraph.clipboard.clear() }) { Text(stringResource(R.string.common_cancel)) }
                    Button(enabled = pasteInto != null, onClick = tap { pasteInto?.let { AppGraph.clipboard.paste(it, context, toast(context)) } }) {
                        Icon(Icons.Rounded.ContentPaste, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (pasteInto == null) stringResource(R.string.browser_open_a_folder) else stringResource(R.string.browser_paste_action))
                    }
                }
            }
        }
    }
}

/** Compression with the choices that matter: name, format, how hard to squeeze, and a password. */
@Composable
fun CompressDialog(items: List<File>, onDismiss: () -> Unit, onCompress: (Compressor.Options) -> Unit) {
    val defaultArchiveName = stringResource(R.string.browser_archive_default_name)
    var name by remember { mutableStateOf(if (items.size == 1) items.first().nameWithoutExtension else defaultArchiveName) }
    var format by remember { mutableStateOf(Compressor.Format.ZIP) }
    var level by remember { mutableStateOf(Compressor.Level.NORMAL) }
    var lock by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val size by androidx.compose.runtime.produceState<Long?>(null, items) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { items.sumOf { FileOps.size(it) } } }
    val mismatch = lock && again.isNotEmpty() && again != password
    val ok = name.isNotBlank() && !name.contains('/') && (!lock || (password.length >= 4 && password == again))
    com.prempoddar.oaf.ui.design.ToolSheet(onDismiss) {
        com.prempoddar.oaf.ui.design.SheetHeader(
            Icons.Rounded.FolderZip, stringResource(R.string.browser_compress_action),
            (if (items.size == 1) items.first().name else pluralStringResource(R.plurals.browser_items_count, items.size, items.size)) + (size?.let { " · ${humanSize(it)}" } ?: ""),
        )
        com.prempoddar.oaf.ui.design.PillTextField(
            name, { name = it }, stringResource(R.string.browser_archive_name), clearable = false,
            isError = name.contains('/'), supporting = if (name.contains('/')) stringResource(R.string.browser_name_no_slash) else null,
            trailing = { Text(".${format.ext}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 16.dp)) },
        )
        com.prempoddar.oaf.ui.design.SheetLabel(stringResource(R.string.browser_format_label))
        val zipDesc = stringResource(R.string.browser_zip_desc)
        val sevenZDesc = stringResource(R.string.browser_sevenz_desc)
        val tarGzDesc = stringResource(R.string.browser_targz_desc)
        val tarXzDesc = stringResource(R.string.browser_tarxz_desc)
        val tarDesc = stringResource(R.string.browser_tar_desc)
        com.prempoddar.oaf.ui.design.OptionGrid(Compressor.Format.entries.toList(), format, onPick = { format = it; if (!it.passwords) lock = false }) { f ->
            when (f) {
                Compressor.Format.ZIP -> Triple(Icons.Rounded.FolderZip, "ZIP", zipDesc)
                Compressor.Format.SEVEN_Z -> Triple(Icons.Rounded.Compress, "7z", sevenZDesc)
                Compressor.Format.TAR_GZ -> Triple(Icons.Rounded.Terminal, "TAR.GZ", tarGzDesc)
                Compressor.Format.TAR_XZ -> Triple(Icons.Rounded.Inventory2, "TAR.XZ", tarXzDesc)
                Compressor.Format.TAR -> Triple(Icons.Rounded.Layers, "TAR", tarDesc)
            }
        }
        if (format != Compressor.Format.TAR) {
            com.prempoddar.oaf.ui.design.SheetLabel(stringResource(R.string.browser_compression_label))
            com.prempoddar.oaf.ui.design.SegmentedBar(Compressor.Level.entries.map { it to stringResource(it.labelRes) }, level) { level = it }
            Text(
                when (level) { Compressor.Level.STORE -> stringResource(R.string.browser_level_store_desc); Compressor.Level.FAST -> stringResource(R.string.browser_level_fast_desc); Compressor.Level.NORMAL -> stringResource(R.string.browser_level_normal_desc); Compressor.Level.MAXIMUM -> stringResource(R.string.browser_level_maximum_desc) },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp),
            )
            size?.let { original ->
                Text(
                    stringResource(R.string.browser_estimated_output, humanSize(Compressor.estimateSize(original, format, level))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                )
            }
        }
        com.prempoddar.oaf.ui.design.SheetLabel(stringResource(R.string.browser_protection))
        com.prempoddar.oaf.ui.design.CardGroup {
            com.prempoddar.oaf.ui.design.ToggleCard(
                Icons.Rounded.Lock, stringResource(R.string.browser_password_label),
                if (format.passwords) stringResource(R.string.browser_password_aes) else stringResource(R.string.browser_password_zip_only),
                lock, enabled = format.passwords,
            ) { lock = it }
            androidx.compose.animation.AnimatedVisibility(lock) {
                com.prempoddar.oaf.ui.design.CardSection {
                    val vt = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation()
                    val kb = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
                    com.prempoddar.oaf.ui.design.PillTextField(password, { password = it }, stringResource(R.string.browser_password_label), clearable = false, keyboardOptions = kb, visualTransformation = vt,
                        supporting = if (password.isNotEmpty() && password.length < 4) stringResource(R.string.browser_password_min) else null,
                        trailing = { IconButton(onClick = tap { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) stringResource(R.string.browser_hide_password) else stringResource(R.string.browser_show_password)) } })
                    com.prempoddar.oaf.ui.design.PillTextField(again, { again = it }, stringResource(R.string.browser_type_again), clearable = false, keyboardOptions = kb, visualTransformation = vt,
                        isError = mismatch, supporting = if (mismatch) stringResource(R.string.browser_passwords_dont_match) else null)
                }
            }
        }
        com.prempoddar.oaf.ui.design.SheetActions(stringResource(R.string.browser_compress_action), Icons.Rounded.FolderZip, ok, onCancel = onDismiss) {
            onCompress(Compressor.Options(name.trim(), format, level, password.takeIf { lock }))
        }
    }
}

@Composable
fun PasswordDialog(name: String, wrong: Boolean, onDismiss: () -> Unit, onUnlock: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, null) },
        title = { Text(stringResource(R.string.browser_locked_name, name)) },
        text = {
            Column {
                Text(if (wrong) stringResource(R.string.browser_password_wrong) else stringResource(R.string.browser_enter_password_extract))
                com.prempoddar.oaf.ui.design.PillTextField(
                    value, { value = it }, stringResource(R.string.browser_password_label), Modifier.padding(top = 12.dp), isError = wrong, clearable = false,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailing = { IconButton(onClick = tap { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) stringResource(R.string.browser_hide_password) else stringResource(R.string.browser_show_password)) } },
                )
            }
        },
        confirmButton = { TextButton(enabled = value.isNotEmpty(), onClick = tap { onUnlock(value) }) { Text(stringResource(R.string.browser_extract_action)) } },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text(stringResource(R.string.common_cancel)) } },
    )
}
