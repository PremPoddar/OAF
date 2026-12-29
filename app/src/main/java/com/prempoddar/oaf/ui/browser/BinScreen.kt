package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R

import androidx.compose.material.icons.rounded.FolderOpen
import com.prempoddar.oaf.ui.design.MiddleText
import com.prempoddar.oaf.ui.design.tap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.files.Bin
import com.prempoddar.oaf.files.CleanUp
import java.io.File
import com.prempoddar.oaf.ui.LocalPaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BinScreen(onBack: () -> Unit, onShow: (File) -> Unit = {}) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tick by remember { mutableIntStateOf(0) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Bin.Item?>(null) }
    val items by produceState<List<Bin.Item>>(emptyList(), tick) {
        value = withContext(Dispatchers.IO) { runCatching { AppGraph.bin.items().sortedByDescending { it.deletedAt } }.getOrDefault(emptyList()) }
    }
    fun io(block: () -> Unit) = scope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { block() }.isSuccess }
        tick++
        if (!ok) snackbar.showSnackbar(context.getString(R.string.browser_that_didnt_work))
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize().background(paper.page)) {
        Column(Modifier.fillMaxSize().padding(top = top)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = tap(onBack)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                Text(stringResource(R.string.browser_bin_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) TextButton(onClick = tap { confirmEmpty = true }) { Text(stringResource(R.string.browser_empty_bin)) }
            }
            Text(stringResource(R.string.browser_bin_retention), style = MaterialTheme.typography.bodySmall, color = paper.muted, modifier = Modifier.padding(horizontal = 20.dp))
            LazyColumn {
                if (items.isEmpty()) item { Text(stringResource(R.string.browser_bin_empty), color = paper.muted, modifier = Modifier.padding(24.dp)) }
                items(items, key = { it.id }) { item ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            MiddleText(item.name, MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.browser_bin_item_from, humanSize(item.size), item.originalPath.substringBeforeLast('/').substringAfterLast('/')), style = MaterialTheme.typography.bodySmall, color = paper.muted)
                        }
                        TextButton(onClick = tap {
                            scope.launch {
                                val target = withContext(Dispatchers.IO) { runCatching { AppGraph.bin.restore(item) }.getOrNull() }
                                tick++
                                if (target == null) {
                                    snackbar.showSnackbar(context.getString(R.string.browser_that_didnt_work))
                                } else {
                                    val folder = target.parentFile?.name.orEmpty()
                                    val message = if (target.name == item.name) context.getString(R.string.browser_restored_to, folder) else context.getString(R.string.browser_restored_as, target.name, folder)
                                    val result = snackbar.showSnackbar(message, actionLabel = context.getString(R.string.browser_show_in_folder))
                                    if (result == SnackbarResult.ActionPerformed) onShow(target)
                                }
                            }
                        }) { Text(stringResource(R.string.browser_restore)) }
                        TextButton(onClick = tap { confirmDelete = item }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
    confirmDelete?.let { item ->
        DeleteForeverDialog(
            names = listOf(item.name),
            onDismiss = { confirmDelete = null },
            onConfirm = {
                confirmDelete = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { AppGraph.bin.purge(item) }.isSuccess }
                    tick++
                    snackbar.showSnackbar(if (ok) context.getString(R.string.browser_deleted_name, item.name) else context.getString(R.string.browser_that_didnt_work))
                }
            },
        )
    }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text(stringResource(R.string.browser_empty_bin_title)) },
            text = { Text(pluralStringResource(R.plurals.browser_empty_bin_message, items.size, items.size)) },
            confirmButton = { TextButton(onClick = tap { confirmEmpty = false; io { AppGraph.bin.empty() } }) { Text(stringResource(R.string.browser_empty_action), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = tap { confirmEmpty = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
fun StorageScreen(onBack: () -> Unit, onShow: (File) -> Unit = {}) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    var usageTick by remember { mutableIntStateOf(0) }
    val usage by produceState<Storage.Usage?>(null, usageTick) {
        value = withContext(Dispatchers.IO) { runCatching { Storage.usage(context) }.getOrNull() }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(Modifier.fillMaxSize().background(paper.page).verticalScroll(rememberScrollState()).padding(top = top)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = tap(onBack)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
            Text(stringResource(R.string.browser_storage_title), style = MaterialTheme.typography.headlineSmall)
        }
        val u = usage ?: run { LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp)); return@Column }
        val used = u.total - u.free
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.browser_used_of, humanSize(used), humanSize(u.total)), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.browser_free_size, humanSize(u.free)), style = MaterialTheme.typography.bodyMedium, color = paper.muted)
            val other = (used - u.images - u.video - u.audio - u.documents).coerceAtLeast(0)
            val parts = listOf(
                Triple(stringResource(R.string.browser_storage_photos), u.images, Color(0xFF7446A6)), Triple(stringResource(R.string.browser_category_videos), u.video, Color(0xFFA63A66)),
                Triple(stringResource(R.string.browser_music_audio), u.audio, Color(0xFF2E7D4F)), Triple(stringResource(R.string.browser_category_documents), u.documents, Color(0xFF2F5D8C)),
                Triple(stringResource(R.string.browser_apps_and_other), other, Color(0xFF8A847A)),
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp).clip(MaterialTheme.shapes.small)) {
                parts.forEach { (_, size, color) ->
                    val w = size.toFloat() / u.total
                    if (w > 0.002f) Column(Modifier.weight(w).background(color).padding(vertical = 8.dp)) {}
                }
                Column(Modifier.weight((u.free.toFloat() / u.total).coerceAtLeast(0.001f)).background(paper.rule).padding(vertical = 8.dp)) {}
            }
            parts.forEach { (label, size, color) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.padding(end = 12.dp).clip(MaterialTheme.shapes.small).background(color).padding(6.dp)) {}
                    Text(label, modifier = Modifier.weight(1f))
                    Text(humanSize(size), color = paper.muted)
                }
            }
        }
        CleanUpSection(onShow) { usageTick++ }
    }
}

/** Suggestions for freeing space: found on request, each one sent to the bin with a tap. */
@Composable
private fun CleanUpSection(onShow: (File) -> Unit, onChanged: () -> Unit = {}) {
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<CleanUp.Report?>(null) }
    var gone by remember { mutableStateOf(setOf<String>()) }
    var pickEmpty by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(setOf<String>()) }
    fun look() {
        report = null
        gone = emptySet()
        scanning = true
        scope.launch {
            report = withContext(Dispatchers.IO) { runCatching { CleanUp.scan(android.os.Environment.getExternalStorageDirectory()) }.getOrNull() }
            scanning = false
        }
    }
    fun toBin(f: File) = scope.launch {
        // Only claim it's gone when it really went.
        val ok = withContext(Dispatchers.IO) { runCatching { AppGraph.bin.delete(f) }.isSuccess }
        if (ok) { gone = gone + f.path; onChanged() }
    }
    val sizes by produceState<Map<String, Long>>(emptyMap(), report) {
        val rep = report
        value = if (rep == null) emptyMap() else withContext(Dispatchers.IO) { (rep.large + rep.installers).associate { it.path to it.length() } }
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.browser_free_up_space), style = MaterialTheme.typography.titleLarge)
        if (!Storage.hasAllFilesAccess()) {
            Text(stringResource(R.string.browser_cleanup_needs_access), color = paper.muted, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        val r = report
        if (r == null) {
            Text(stringResource(R.string.browser_cleanup_intro), color = paper.muted, style = MaterialTheme.typography.bodyMedium)
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
            else Button(onClick = tap { look() }, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.browser_look_for_clear)) }
            return@Column
        }
        if (r.isEmpty) { Text(stringResource(R.string.browser_cleanup_nothing), color = paper.muted); return@Column }

        @Composable fun Heading(title: String, note: String) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = paper.muted)
        }
        @Composable fun FileLine(f: File, detail: String) {
            if (f.path in gone) return
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MiddleText(f.name, MaterialTheme.typography.bodyLarge)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = paper.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = tap { onShow(f) }) { Icon(Icons.Rounded.FolderOpen, stringResource(R.string.browser_show_name_in_folder, f.name), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                TextButton(onClick = tap { toBin(f) }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
            }
        }
        fun where(f: File) = f.parentFile?.name ?: ""

        if (r.large.isNotEmpty()) {
            Heading(stringResource(R.string.browser_big_files), stringResource(R.string.browser_big_files_note, humanSize(CleanUp.LARGE_BYTES)))
            r.large.forEach { FileLine(it, stringResource(R.string.browser_size_in_folder, humanSize(sizes[it.path] ?: 0L), where(it))) }
        }
        val dupes = r.duplicates.map { d -> d.copy(files = d.files.filter { it.path !in gone }) }.filter { it.files.size > 1 }
        if (dupes.isNotEmpty()) {
            Heading(stringResource(R.string.browser_copies_heading), stringResource(R.string.browser_copies_note, humanSize(dupes.sumOf { it.spare })))
            dupes.take(30).forEach { d ->
                Text(pluralStringResource(R.plurals.browser_copies_of, d.files.size, d.files.size, d.files[0].name, humanSize(d.size)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                Text(stringResource(R.string.browser_keeping_copy_in, where(d.files[0])), style = MaterialTheme.typography.bodySmall, color = paper.muted)
                d.files.drop(1).forEach { FileLine(it, stringResource(R.string.browser_copy_in_path, it.parent.orEmpty())) }
            }
        }
        if (r.installers.isNotEmpty()) {
            Heading(stringResource(R.string.browser_old_installers), stringResource(R.string.browser_old_installers_note))
            r.installers.forEach { FileLine(it, stringResource(R.string.browser_size_in_folder, humanSize(sizes[it.path] ?: 0L), where(it))) }
        }
        val empties = r.emptyFolders.filter { it.path !in gone }
        if (empties.isNotEmpty()) {
            Heading(stringResource(R.string.browser_empty_folders), pluralStringResource(R.plurals.browser_empty_folders_note, empties.size, empties.size))
            empties.take(10).forEach { Text(it.path.removePrefix(android.os.Environment.getExternalStorageDirectory().path), style = MaterialTheme.typography.bodySmall, color = paper.muted) }
            if (empties.size > 10) Text(pluralStringResource(R.plurals.browser_and_more_count, empties.size - 10, empties.size - 10), style = MaterialTheme.typography.bodySmall, color = paper.muted)
            TextButton(onClick = tap {
                checked = empties.map { it.path }.toSet()
                pickEmpty = true
            }) { Text(stringResource(R.string.browser_remove_empty_folders)) }
            if (pickEmpty) {
                val choices = empties
                val rootPath = android.os.Environment.getExternalStorageDirectory().path
                AlertDialog(
                    onDismissRequest = { pickEmpty = false },
                    title = {
                        Text(if (checked.isEmpty()) stringResource(R.string.browser_remove_empty_folders_title) else pluralStringResource(R.plurals.browser_remove_empty_folders_count, checked.size, checked.size))
                    },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            choices.forEach { f ->
                                val on = f.path in checked
                                val toggle = { v: Boolean -> checked = if (v) checked + f.path else checked - f.path }
                                Row(
                                    Modifier.fillMaxWidth().clickable { toggle(!on) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = on, onCheckedChange = toggle)
                                    Text(f.path.removePrefix(rootPath), modifier = Modifier.padding(start = 4.dp))
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = checked.isNotEmpty(),
                            onClick = tap {
                                val chosen = choices.filter { it.path in checked }
                                pickEmpty = false
                                scope.launch {
                                    // Nothing is inside them, so there's nothing for the bin to keep.
                                    val removed = withContext(Dispatchers.IO) { chosen.filter { it.delete() }.map { it.path } }
                                    gone = gone + removed
                                    if (removed.isNotEmpty()) onChanged()
                                }
                            },
                        ) { Text(stringResource(R.string.common_remove), color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(onClick = tap { pickEmpty = false }) { Text(stringResource(R.string.common_cancel)) } },
                )
            }
        }
        TextButton(onClick = tap { look() }, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.browser_look_again)) }
    }
}
