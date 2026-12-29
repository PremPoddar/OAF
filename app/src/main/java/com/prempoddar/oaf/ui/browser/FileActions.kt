package com.prempoddar.oaf.ui.browser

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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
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
        Toast.makeText(context, "Folders can't be shared; compress them first", Toast.LENGTH_SHORT).show()
        return
    }
    val uris = ArrayList(plain.map { fileUri(context, it) })
    val mimes = plain.map(::mimeOf).distinct()
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).setType(mimes.first()).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).setType(if (mimes.size == 1) mimes.first() else "*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, if (plain.size == 1) "Share ${plain.first().name}" else "Share ${plain.size} files"))
}

fun openWith(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(context, file), mimeOf(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, "Open ${file.name} with"))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No other app can open this", Toast.LENGTH_SHORT).show()
    }
}

private fun isArchive(f: File) = f.isFile && kindOf(f).family == FileKind.Family.ARCHIVE

/** The folder that holds [files], or their nearest shared parent folder when there are several. */
fun originalDirectory(files: List<File>): File? {
    val dirs = files.mapNotNull { it.parentFile?.absoluteFile }.distinct()
    if (dirs.isEmpty()) return null
    var common = dirs.first()
    for (dir in dirs.drop(1)) {
        while (common != null && !isInside(dir, common)) common = common.parentFile
        if (common == null) return null
    }
    return common
}

private fun isInside(dir: File, parent: File): Boolean {
    var at: File? = dir
    while (at != null) {
        if (at == parent) return true
        at = at.parentFile
    }
    return false
}

fun toast(context: Context): (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }

fun compress(context: Context, items: List<File>, options: Compressor.Options) {
    val dir = items.first().parentFile ?: return
    AppGraph.clipboard.run("Compressing", toast(context)) { Compressor.compress(items, dir, options) }
}

/** Extracts beside the archive; a locked archive calls [onLocked] (wrong = the password failed). */
fun extract(context: Context, archive: File, password: String? = null, onLocked: (Boolean) -> Unit = {}) {
    AppGraph.clipboard.run("Extracting", toast(context)) {
        val head = archive.inputStream().use { s -> ByteArray(512).also { s.read(it) } }
        val type = Archives.typeOf(archive.name, head) ?: throw java.io.IOException("This archive type can't be extracted")
        val stem = archive.name.substringBefore(".tar.").substringBeforeLast('.')
        try {
            Archives.list(archive, type, password)
        } catch (e: Archives.PasswordNeeded) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onLocked(e.wrong) }
            return@run
        }
        val dir = FileOps.freeName(archive.parentFile!!, stem).apply { mkdirs() }
        try { Archives.extractAll(archive, type, dir, password = password) } catch (e: Exception) { dir.deleteRecursively(); throw e }
    }
}

/** A short list of names for a delete prompt: "a.txt", "a.txt and b.pdf", "a.txt, b.pdf and 2 more". */
private fun namesSummary(names: List<String>): String = when {
    names.isEmpty() -> "This item"
    names.size == 1 -> "“${names[0]}”"
    names.size == 2 -> "“${names[0]}” and “${names[1]}”"
    else -> "“${names[0]}”, “${names[1]}” and ${names.size - 2} more"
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
                    if (count == 1) "Delete this item?" else "Delete $count items?",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(namesSummary(names), style = MaterialTheme.typography.bodyMedium, color = s.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Move to bin keeps ${if (count == 1) "it" else "them"} for 30 days. Delete forever can't be undone.",
                    style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant,
                )
                Spacer(Modifier.height(22.dp))
                Button(onClick = tap(onMoveToBin), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Text("Move to bin")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { Haptics.reject(); onDeleteForever() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = s.error),
                    border = BorderStroke(1.dp, s.error.copy(alpha = 0.45f)),
                ) { Text("Delete forever") }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = tap(onDismiss), modifier = Modifier.fillMaxWidth()) {
                    Text("Cancel", color = s.onSurfaceVariant)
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
        title = { Text("Delete forever?") },
        text = { Text("${namesSummary(names)} will be gone for good. This can't be undone.") },
        confirmButton = {
            TextButton(
                onClick = { Haptics.reject(); onConfirm() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete forever") }
        },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text("Cancel") } },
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
                TextButton(onClick = tap(onDone)) { Text("Clear") }
                Text(
                    if (ok.size == selected.size) "${ok.size} chosen" else "${ok.size} of ${selected.size} can be sent",
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Button(enabled = ok.isNotEmpty() && (picker.multiple || ok.size == 1), onClick = { picker.send(ok) }) {
                    Text(if (picker.multiple) "Send ${ok.size}" else "Send")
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
        onDone()
        val moved = mutableListOf<Bin.Item>()
        AppGraph.clipboard.run("Moving to the bin", toast(context), onDone = {
            val restored = moved.toList()
            say(if (restored.size == 1) "Moved to bin" else "${restored.size} items moved to bin") {
                AppGraph.clipboard.run("Restoring", toast(context)) {
                    restored.forEach { AppGraph.bin.restore(it) }
                }
            }
        }) {
            items.forEach { moved += AppGraph.bin.delete(it) }
        }
    }
    fun deleteForever(items: List<File>) {
        onDone()
        AppGraph.clipboard.run("Deleting", toast(context), onDone = {
            say(if (items.size == 1) "Deleted permanently" else "${items.size} items deleted permanently")
        }) {
            val failed = items.firstOrNull { !it.deleteRecursively() }
            if (failed != null) error("Couldn't delete ${failed.name}")
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
            Action(Icons.Rounded.ContentCopy, "Copy") { AppGraph.clipboard.copy(selected.toList()); onDone() }
            Action(Icons.Rounded.ContentCut, "Cut") { AppGraph.clipboard.cut(selected.toList()); onDone() }
            Action(Icons.Rounded.Share, "Share") { shareAll(context, selected.toList()) }
            Action(Icons.Rounded.Delete, "Delete") { if (settings?.confirmDelete != false) confirm = true else moveToBin() }
            androidx.compose.foundation.layout.Box {
                Action(Icons.Rounded.MoreVert, "More") { menu = true }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (one != null) DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = tap { menu = false; onRename(one) })
                    if (selected.size > 1) DropdownMenuItem(text = { Text("Rename all") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = tap { menu = false; onBatchRename(selected.toList()) })
                    DropdownMenuItem(text = { Text("Compress") }, leadingIcon = { Icon(Icons.Rounded.FolderZip, null) }, onClick = tap { menu = false; compressing = selected.toList() })
                    if (one != null && isArchive(one)) DropdownMenuItem(text = { Text("Extract here") }, leadingIcon = { Icon(Icons.Rounded.Unarchive, null) }, onClick = tap { menu = false; extract(context, one) { wrong -> locked = one to wrong }; onDone() })
                    if (one != null && one.isFile) DropdownMenuItem(text = { Text("Open with") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }, onClick = tap { menu = false; openWith(context, one) })
                    DropdownMenuItem(text = { Text("Copy pathname") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = tap {
                        menu = false
                        val text = selected.joinToString("\n") { it.absolutePath }
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("Path", text))
                        android.widget.Toast.makeText(context, if (selected.size == 1) "Path copied" else "${selected.size} paths copied", android.widget.Toast.LENGTH_SHORT).show()
                    })
                    if (one != null) DropdownMenuItem(text = { Text("Details") }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = tap { menu = false; onDetails(one) })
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
        CompressDialog(items, onDismiss = { compressing = null }) { options -> compressing = null; compress(context, items, options); onDone() }
    }
    locked?.let { (file, wrong) ->
        PasswordDialog(file.name, wrong, onDismiss = { locked = null }) { pw -> locked = null; extract(context, file, pw) { w -> locked = file to w } }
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
                        Text(j.label, style = MaterialTheme.typography.titleSmall)
                        if (p != null && p.total > 0) Text("${humanSize(p.done)} of ${humanSize(p.total)}" + if (p.current.isNotEmpty()) " · ${p.current}" else "", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = tap { AppGraph.clipboard.cancel() }) { Text("Cancel") }
                }
                if (p != null && p.total > 0) LinearProgressIndicator(progress = { (p.done.toFloat() / p.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp))
            } else if (c != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (c.mode == ClipMode.CUT) Icons.Rounded.ContentCut else Icons.Rounded.ContentCopy, null)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "${c.files.size} item${if (c.files.size == 1) "" else "s"} to ${if (c.mode == ClipMode.CUT) "move" else "copy"}",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = tap { AppGraph.clipboard.clear() }) { Text("Cancel") }
                    Button(enabled = pasteInto != null, onClick = tap { pasteInto?.let { AppGraph.clipboard.paste(it, toast(context)) } }) {
                        Icon(Icons.Rounded.ContentPaste, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (pasteInto == null) "Open a folder" else "Paste")
                    }
                }
            }
        }
    }
}

/** Compression with the choices that matter: name, format, how hard to squeeze, and a password. */
@Composable
fun CompressDialog(items: List<File>, onDismiss: () -> Unit, onCompress: (Compressor.Options) -> Unit) {
    var name by remember { mutableStateOf(if (items.size == 1) items.first().nameWithoutExtension else "Archive") }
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
            Icons.Rounded.FolderZip, "Compress",
            (if (items.size == 1) items.first().name else "${items.size} items") + (size?.let { " · ${humanSize(it)}" } ?: ""),
        )
        com.prempoddar.oaf.ui.design.PillTextField(
            name, { name = it }, "Archive name", clearable = false,
            isError = name.contains('/'), supporting = if (name.contains('/')) "A name can't contain /" else null,
            trailing = { Text(".${format.ext}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 16.dp)) },
        )
        com.prempoddar.oaf.ui.design.SheetLabel("Format")
        com.prempoddar.oaf.ui.design.OptionGrid(Compressor.Format.entries.toList(), format, onPick = { format = it; if (!it.passwords) lock = false }) { f ->
            when (f) {
                Compressor.Format.ZIP -> Triple(Icons.Rounded.FolderZip, "ZIP", "Opens on any phone or computer")
                Compressor.Format.SEVEN_Z -> Triple(Icons.Rounded.Compress, "7z", "The smallest files")
                Compressor.Format.TAR_GZ -> Triple(Icons.Rounded.Terminal, "TAR.GZ", "Common on Linux and Mac")
                Compressor.Format.TAR_XZ -> Triple(Icons.Rounded.Inventory2, "TAR.XZ", "Smaller, a little slower")
                Compressor.Format.TAR -> Triple(Icons.Rounded.Layers, "TAR", "Bundled, not made smaller")
            }
        }
        if (format != Compressor.Format.TAR) {
            com.prempoddar.oaf.ui.design.SheetLabel("Compression")
            com.prempoddar.oaf.ui.design.SegmentedBar(Compressor.Level.entries.map { it to it.label }, level) { level = it }
            Text(
                when (level) { Compressor.Level.STORE -> "Fastest; files keep their size."; Compressor.Level.FAST -> "Quick, a little smaller."; Compressor.Level.NORMAL -> "A good balance of size and speed."; Compressor.Level.MAXIMUM -> "Smallest file; takes longest." },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp),
            )
            size?.let { original ->
                Text(
                    "Estimated output: ~${humanSize(Compressor.estimateSize(original, format, level))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                )
            }
        }
        com.prempoddar.oaf.ui.design.SheetLabel("Protection")
        com.prempoddar.oaf.ui.design.CardGroup {
            com.prempoddar.oaf.ui.design.ToggleCard(
                Icons.Rounded.Lock, "Password",
                if (format.passwords) "Locked with AES-256 encryption" else "Only ZIP archives can have a password",
                lock, enabled = format.passwords,
            ) { lock = it }
            androidx.compose.animation.AnimatedVisibility(lock) {
                com.prempoddar.oaf.ui.design.CardSection {
                    val vt = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation()
                    val kb = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
                    com.prempoddar.oaf.ui.design.PillTextField(password, { password = it }, "Password", clearable = false, keyboardOptions = kb, visualTransformation = vt,
                        supporting = if (password.isNotEmpty() && password.length < 4) "At least 4 characters" else null,
                        trailing = { IconButton(onClick = tap { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Hide password" else "Show password") } })
                    com.prempoddar.oaf.ui.design.PillTextField(again, { again = it }, "Type it again", clearable = false, keyboardOptions = kb, visualTransformation = vt,
                        isError = mismatch, supporting = if (mismatch) "The passwords don't match" else null)
                }
            }
        }
        com.prempoddar.oaf.ui.design.SheetActions("Compress", Icons.Rounded.FolderZip, ok, onCancel = onDismiss) {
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
        title = { Text("“$name” is locked") },
        text = {
            Column {
                Text(if (wrong) "That password didn't work. Try again." else "Enter its password to extract it.")
                com.prempoddar.oaf.ui.design.PillTextField(
                    value, { value = it }, "Password", Modifier.padding(top = 12.dp), isError = wrong, clearable = false,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailing = { IconButton(onClick = tap { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Hide password" else "Show password") } },
                )
            }
        },
        confirmButton = { TextButton(enabled = value.isNotEmpty(), onClick = tap { onUnlock(value) }) { Text("Extract") } },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text("Cancel") } },
    )
}
