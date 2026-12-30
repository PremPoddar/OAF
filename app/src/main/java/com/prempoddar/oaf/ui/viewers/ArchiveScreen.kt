package com.prempoddar.oaf.ui.viewers

import com.prempoddar.oaf.ui.design.tap
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Lock
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.archive.ArchiveEntry
import com.prempoddar.oaf.archive.ArchiveType
import com.prempoddar.oaf.archive.Archives
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.format.Detector
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.io.readNBytesCompat
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.ViewerScaffold
import com.prempoddar.oaf.ui.browser.KindMark
import com.prempoddar.oaf.ui.browser.humanSize
import com.prempoddar.oaf.ui.browser.thumbTypeOf
import com.prempoddar.oaf.ui.rememberChrome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

private sealed interface ArchiveState {
    class Ready(val file: File, val type: ArchiveType, val entries: List<ArchiveEntry>) : ArchiveState
    class Failed(val reason: String) : ArchiveState
    /** Locked: waiting for a password ([wrong] if the last one didn't work). */
    class Locked(val wrong: Boolean) : ArchiveState
}

/** Kind from the name alone, for showing what's inside without unpacking it. */
private fun kindOf(name: String): FileKind = runCatching { Detector.detect(name, null, ByteArray(0), { emptyList() }, { null }).kind }.getOrDefault(FileKind.UNKNOWN)

/** Entries larger than this keep their type mark instead of being unpacked just for a preview. */
private const val MAX_PREVIEW_BYTES = 64L * 1024 * 1024

/** The cache path for an entry; [ArchiveEntry.path] is already cleaned of escapes. */
internal fun archivePreviewPath(cache: File, entry: ArchiveEntry): File = File(cache, entry.path)

/** Stages selected entries under [root] so the clipboard can copy them into a folder later. */
internal fun stageArchiveEntries(archive: File, type: ArchiveType, entries: List<ArchiveEntry>, password: String?, root: File): List<File> {
    root.mkdirs()
    return entries.map { e ->
        val target = File(root, e.name)
        if (e.isDirectory) {
            target.mkdirs()
            Archives.extractAll(archive, type, target, e.path.trimEnd('/') + "/", password = password)
        } else {
            Archives.extract(archive, type, e.path, target, password)
        }
        target
    }
}

/**
 * A preview for one entry inside an archive: unpacked into the cache on demand when the entry
 * has a preview type and is not too big. The type mark shows immediately while it unpacks.
 */
@Composable
private fun ArchiveEntryMark(
    entry: ArchiveEntry, kind: FileKind?, source: File, type: ArchiveType, cache: File, password: String?, filled: Boolean,
) {
    val previewable = kind != null && thumbTypeOf(kind) != null && entry.size in 0..MAX_PREVIEW_BYTES
    val target = remember(cache.path, entry.path) { archivePreviewPath(cache, entry) }
    var local by remember(cache.path, entry.path, entry.size) {
        mutableStateOf(if (previewable && target.isFile && target.length() == entry.size) target else null)
    }
    LaunchedEffect(cache.path, entry.path, entry.size, previewable) {
        if (!previewable || local != null) return@LaunchedEffect
        local = withContext(Dispatchers.IO) {
            runCatching {
                if (target.isFile && target.length() == entry.size) return@runCatching target
                target.parentFile?.mkdirs()
                val part = File(target.parentFile, target.name + ".part")
                Archives.extract(source, type, entry.path, part, password)
                if (entry.size >= 0 && part.length() != entry.size) { part.delete(); null }
                else if (part.renameTo(target) || target.length() == entry.size) target else null
            }.getOrNull()
        }
    }
    KindMark(if (entry.isDirectory) null else kind, local, filled = filled)
}

/** Browses an archive like a folder; files open straight from it, and it can be unpacked. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(source: DocSource, onBack: () -> Unit, onOpen: (DocSource) -> Unit) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf<String?>(null) }
    val state by produceState<ArchiveState?>(null, source, password) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = source.local(context)
                val type = Archives.typeOf(source.name, file.inputStream().use { it.readNBytesCompat(512) }) ?: error("OAF doesn't know this kind of archive")
                ArchiveState.Ready(file, type, Archives.list(file, type, password))
            }.getOrElse { if (it is Archives.PasswordNeeded) ArchiveState.Locked(it.wrong) else ArchiveState.Failed(it.message ?: "Couldn't read this archive") }
        }
    }
    var folder by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    val cache = remember { File(context.cacheDir, "archive/${source.uri.toString().hashCode().toUInt()}") }

    fun open(s: ArchiveState.Ready, e: ArchiveEntry) = scope.launch {
        working = true
        val f = File(cache, e.path)
        val ok = withContext(Dispatchers.IO) { runCatching { if (!f.exists() || f.length() != e.size) Archives.extract(s.file, s.type, e.path, f, password) } }
        working = false
        ok.onSuccess { onOpen(DocSource.fromFile(f, readOnly = true)) }.onFailure { Toast.makeText(context, it.message ?: "Couldn't open ${e.name}", Toast.LENGTH_SHORT).show() }
    }

    fun copySelected(s: ArchiveState.Ready, chosen: List<ArchiveEntry>) = scope.launch {
        if (chosen.isEmpty()) return@launch
        working = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val root = File(context.cacheDir, "archive/staging/${source.uri.toString().hashCode().toUInt()}")
                root.deleteRecursively()
                root.mkdirs()
                stageArchiveEntries(s.file, s.type, chosen, password, root)
            }
        }
        working = false
        result.onSuccess { files ->
            AppGraph.clipboard.copy(files)
            selected.clear()
            Toast.makeText(context, "Copied ${files.size} item${if (files.size == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(context, it.message ?: "Couldn't copy", Toast.LENGTH_SHORT).show() }
    }

    val extractTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        val s = state as? ArchiveState.Ready ?: return@rememberLauncherForActivityResult
        tree ?: return@rememberLauncherForActivityResult
        scope.launch {
            working = true
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    // Unpacked into the cache first, then copied into the chosen folder.
                    val temp = File(context.cacheDir, "unpack").apply { deleteRecursively(); mkdirs() }
                    val count = Archives.extractAll(s.file, s.type, temp, folder, password = password)
                    val root = DocumentFile.fromTreeUri(context, tree) ?: error("Can't write there")
                    val base = root.createDirectory(source.name.substringBefore('.').ifBlank { "Extracted" }) ?: root
                    copyInto(context, temp, base)
                    temp.deleteRecursively()
                    count
                }
            }
            working = false
            Toast.makeText(context, n.fold({ "Extracted $it file${if (it == 1) "" else "s"}" }, { it.message ?: "Couldn't extract" }), Toast.LENGTH_LONG).show()
        }
    }

    fun extractHere(s: ArchiveState.Ready) = scope.launch {
        working = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val parent = source.file!!.parentFile!!
                val dir = FileOps.freeName(parent, source.name.substringBefore('.').ifBlank { "Extracted" }).apply { mkdirs() }
                Archives.extractAll(s.file, s.type, dir, folder, password = password) to dir
            }
        }
        working = false
        Toast.makeText(context, result.fold({ (n, dir) -> "Extracted $n file${if (n == 1) "" else "s"} to ${dir.name}" }, { it.message ?: "Couldn't extract" }), Toast.LENGTH_LONG).show()
    }

    BackHandler(enabled = folder.isNotEmpty()) { folder = folder.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } }

    ViewerScaffold(
        title = source.name,
        subtitle = when (val s = state) {
            is ArchiveState.Ready -> (if (folder.isEmpty()) "" else "/${folder.trimEnd('/')} · ") + "${s.entries.count { !it.isDirectory }} files · ${s.type.name.replace('_', ' ').lowercase()}"
            else -> "Archive"
        },
        chrome = rememberChrome(), autoHide = false, themeToggle = false, onBack = onBack,
        actions = {
            val s = state as? ArchiveState.Ready
            if (working) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            if (s != null) Box {
                IconButton(onClick = tap { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    val what = if (folder.isEmpty()) "everything" else "this folder"
                    val parentWritable = source.file?.parentFile?.canWrite() == true
                    if (parentWritable && !source.readOnly) DropdownMenuItem(text = { Text("Extract $what here") }, leadingIcon = { Icon(Icons.Rounded.Unarchive, null) }, onClick = tap { menu = false; extractHere(s) })
                    DropdownMenuItem(text = { Text("Extract $what to") }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) }, onClick = tap { menu = false; extractTree.launch(null) })
                    DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = tap { menu = false; shareSource(context, source) })
                    if (!source.readOnly) DropdownMenuItem(text = { Text("Open with") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }, onClick = tap { menu = false; openElsewhere(context, source) })
                }
            }
        },
    ) {
        val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 64.dp
        when (val s = state) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is ArchiveState.Failed -> ViewerError(source.name, s.reason, onOpenWith = if (source.readOnly) null else ({ openElsewhere(context, source) }), onBack = onBack)
            is ArchiveState.Locked -> ArchivePassword(s.wrong, onBack, onUnlock = { password = it })
            is ArchiveState.Ready -> {
                val here = remember(s, folder) {
                    s.entries.filter { it.parent == folder.trimEnd('/') && it.path != folder }
                        .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                }
                Box(Modifier.fillMaxSize()) {
                    if (here.isEmpty()) Text("Nothing in here", color = paper.muted, modifier = Modifier.padding(24.dp).padding(top = top))
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = top + 4.dp, bottom = if (selected.isEmpty()) 24.dp else 96.dp)) {
                        items(here, key = { it.path }) { e ->
                            val picked = e.path in selected
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(if (picked) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                    .combinedClickable(
                                        onClick = {
                                            if (selected.isNotEmpty()) {
                                                if (picked) selected.remove(e.path) else selected.add(e.path)
                                            } else if (e.isDirectory) folder = e.path.trimEnd('/') + "/"
                                            else open(s, e)
                                        },
                                        onLongClick = { if (picked) selected.remove(e.path) else selected.add(e.path) },
                                    ).padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                val entryKind = remember(e.name) { kindOf(e.name) }
                                ArchiveEntryMark(
                                    e, if (e.isDirectory) null else entryKind, s.file, s.type, cache, password,
                                    filled = e.isDirectory && s.entries.any { it.parent == e.path.trimEnd('/') },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val bits = listOfNotNull(
                                        if (e.isDirectory) "${s.entries.count { it.parent == e.path.trimEnd('/') }} items" else e.size.takeIf { it >= 0 }?.let { humanSize(it) },
                                        e.modified?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) },
                                    )
                                    Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = paper.muted)
                                }
                            }
                        }
                    }
                    if (selected.isNotEmpty()) {
                        Surface(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.extraLarge, tonalElevation = 2.dp,
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${selected.size} selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                                TextButton(onClick = tap { selected.clear() }) { Text("Clear") }
                                TextButton(onClick = tap { copySelected(s, s.entries.filter { it.path in selected }) }) { Text("Copy") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyInto(context: Context, from: File, to: DocumentFile) {
    from.listFiles()?.forEach { f ->
        if (f.isDirectory) copyInto(context, f, to.findFile(f.name)?.takeIf { it.isDirectory } ?: to.createDirectory(f.name) ?: return@forEach)
        else {
            val target = to.createFile("application/octet-stream", f.name) ?: return@forEach
            context.contentResolver.openOutputStream(target.uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
        }
    }
}

/** Asks for an archive's password; shown again (with a note) if it was wrong. */
@Composable
private fun ArchivePassword(wrong: Boolean, onCancel: () -> Unit, onUnlock: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(androidx.compose.material.icons.Icons.Rounded.Lock, null) },
        title = { Text("Password protected") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(if (wrong) "That password didn't work. Try again." else "Enter the password to open this archive.")
                com.prempoddar.oaf.ui.design.PillTextField(
                    value, { value = it }, "Password", Modifier.padding(top = 12.dp), isError = wrong, clearable = false,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailing = { androidx.compose.material3.IconButton(onClick = tap { show = !show }) { Icon(if (show) androidx.compose.material.icons.Icons.Rounded.VisibilityOff else androidx.compose.material.icons.Icons.Rounded.Visibility, if (show) "Hide password" else "Show password") } },
                )
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(enabled = value.isNotEmpty(), onClick = tap { onUnlock(value) }) { Text("Open") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = tap(onCancel)) { Text("Cancel") } },
    )
}
