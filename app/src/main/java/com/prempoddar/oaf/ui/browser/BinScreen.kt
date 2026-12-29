package com.prempoddar.oaf.ui.browser

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import com.prempoddar.oaf.format.Detector
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.IconTile
import com.prempoddar.oaf.ui.design.MiddleText
import com.prempoddar.oaf.ui.design.TonalBigButton
import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun BinScreen(onBack: () -> Unit, onShow: (File) -> Unit = {}) {
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tick by remember { mutableIntStateOf(0) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Bin.Item?>(null) }
    val all by produceState<List<Bin.Item>?>(null, tick) {
        value = withContext(Dispatchers.IO) { AppGraph.bin.items().sortedByDescending { it.deletedAt } }
    }
    val items = all.orEmpty()
    fun io(block: () -> Unit) = scope.launch { withContext(Dispatchers.IO) { block() }; tick++ }
    fun restore(item: Bin.Item) = scope.launch {
        val target = withContext(Dispatchers.IO) { AppGraph.bin.restore(item) }
        tick++
        val folder = target.parentFile?.name.orEmpty().ifEmpty { "Storage" }
        val message = if (target.name == item.name) "Restored to $folder" else "Restored as ${target.name} to $folder"
        val result = snackbar.showSnackbar(message, actionLabel = "Show in folder")
        if (result == SnackbarResult.ActionPerformed) onShow(target)
    }

    Box(Modifier.fillMaxSize().background(paper.page)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 12.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = tap(onBack)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Bin", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) {
                    TextButton(onClick = tap { confirmEmpty = true }) {
                        Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Empty bin")
                    }
                }
            }
            if (all == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item { BinSummary(items) }
                    if (items.isEmpty()) {
                        item {
                            EmptyState(
                                Icons.Rounded.DeleteOutline, "The bin is empty",
                                "Files you delete appear here for 30 days before they are removed for good.",
                                action = { TonalBigButton("Done", onBack, icon = Icons.Rounded.CheckCircle, modifier = Modifier.padding(horizontal = 32.dp)) },
                            )
                        }
                    } else {
                        items(items, key = { it.id }) { item ->
                            BinRow(
                                item = item,
                                onRestore = { restore(item) },
                                onDelete = { confirmDelete = item },
                            )
                        }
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
                    withContext(Dispatchers.IO) { AppGraph.bin.purge(item) }
                    tick++
                    snackbar.showSnackbar("Deleted ${item.name}")
                }
            },
        )
    }
    if (confirmEmpty) {
        val count = items.size
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty the bin?") },
            text = { Text("$count item${if (count == 1) "" else "s"} will be deleted for good.") },
            confirmButton = { TextButton(onClick = tap { confirmEmpty = false; io { AppGraph.bin.empty() } }) { Text("Empty", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = tap { confirmEmpty = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BinSummary(items: List<Bin.Item>) {
    val container = MaterialTheme.colorScheme.secondaryContainer
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    val total = items.sumOf { it.size }
    Surface(shape = MaterialTheme.shapes.extraLarge, color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconTile(Icons.Rounded.DeleteOutline, container = content.copy(alpha = 0.12f), tint = content, size = 52.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        items.isEmpty() -> "The bin is empty"
                        items.size == 1 -> "1 item in the bin"
                        else -> "${items.size} items in the bin"
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    if (total > 0) "${humanSize(total)} · kept for 30 days" else "Deleted files are kept for 30 days",
                    style = MaterialTheme.typography.bodyMedium, color = content.copy(alpha = 0.78f),
                )
            }
        }
    }
}

@Composable
private fun BinRow(item: Bin.Item, onRestore: () -> Unit, onDelete: () -> Unit) {
    val paper = LocalPaper.current
    val file = remember(item.id) { AppGraph.bin.file(item) }
    val kind = remember(item.name) { Detector.detect(item.name, null, ByteArray(0)).kind }
    val folder = item.originalPath.substringBeforeLast('/').substringAfterLast('/').ifEmpty { "Storage" }
    val date = remember(item.deletedAt) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.deletedAt)) }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KindMark(kind, file, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    MiddleText(item.name, MaterialTheme.typography.titleMedium)
                    Text(
                        "${humanSize(item.size)} · from $folder · $date",
                        style = MaterialTheme.typography.bodySmall, color = paper.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = tap(onRestore)) {
                    Icon(Icons.Rounded.Restore, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restore")
                }
                TextButton(onClick = tap(onDelete)) {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(6.dp))
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun StorageScreen(onBack: () -> Unit, onShow: (File) -> Unit = {}) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    var tick by remember { mutableIntStateOf(0) }
    val usage by produceState<Storage.Usage?>(null, tick) { value = withContext(Dispatchers.IO) { Storage.usage(context) } }
    Box(Modifier.fillMaxSize().background(paper.page)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = tap(onBack)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Storage", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = tap { tick++ }) { Icon(Icons.Rounded.Refresh, "Refresh storage use") }
            }
            val u = usage
            if (u == null) {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            StorageUsageCard(u)
            Spacer(Modifier.height(12.dp))
            CleanUpSection(onShow)
        }
    }
}

@Composable
private fun StorageUsageCard(u: Storage.Usage) {
    val paper = LocalPaper.current
    val container = MaterialTheme.colorScheme.secondaryContainer
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    val total = u.total.coerceAtLeast(1)
    val used = (u.total - u.free).coerceAtLeast(0)
    val other = (used - u.images - u.video - u.audio - u.documents).coerceAtLeast(0)
    val parts = listOf(
        Triple("Photos & images", u.images, Color(0xFF7446A6)), Triple("Videos", u.video, Color(0xFFA63A66)),
        Triple("Music & audio", u.audio, Color(0xFF2E7D4F)), Triple("Documents", u.documents, Color(0xFF2F5D8C)),
        Triple("Apps & other", other, Color(0xFF8A847A)),
    )
    Surface(
        shape = MaterialTheme.shapes.extraLarge, color = container, contentColor = content,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(Icons.Rounded.Storage, container = content.copy(alpha = 0.12f), tint = content, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text("${humanSize(used)} used", style = MaterialTheme.typography.headlineSmall)
                    Text("of ${humanSize(u.total)} · ${humanSize(u.free)} free", style = MaterialTheme.typography.bodyMedium, color = content.copy(alpha = 0.78f))
                }
                Surface(shape = CircleShape, color = content.copy(alpha = 0.12f)) {
                    Text(
                        "${(used * 100.0 / total).toInt().coerceIn(0, 100)}%",
                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(content.copy(alpha = 0.12f))) {
                parts.forEach { (_, size, color) ->
                    val w = size.toFloat() / total
                    if (w > 0.002f) Box(Modifier.weight(w).fillMaxHeight().background(color))
                }
                val freeW = u.free.toFloat() / total
                if (freeW > 0.002f) Box(Modifier.weight(freeW).fillMaxHeight())
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                parts.filter { it.second > 0 }.forEach { (label, size, color) ->
                    StorageLegendRow(label, "${size * 100.0 / total}", size, color)
                }
                StorageLegendRow("Free", "${u.free * 100.0 / total}", u.free, content.copy(alpha = 0.25f))
            }
        }
    }
}

@Composable
private fun StorageLegendRow(label: String, percent: String, size: Long, color: Color) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text("${percent.formatPercent()}%", style = MaterialTheme.typography.bodySmall, color = paper.muted, modifier = Modifier.width(44.dp))
        Text(humanSize(size), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun String.formatPercent(): String = toDoubleOrNull()?.let { if (it < 10 && it > 0) "%.1f".format(it) else "%.0f".format(it) } ?: ""

/** Suggestions for freeing space: found on request, each one sent to the bin with a tap. */
@Composable
private fun CleanUpSection(onShow: (File) -> Unit) {
    val context = LocalContext.current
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
            report = withContext(Dispatchers.IO) { CleanUp.scan(android.os.Environment.getExternalStorageDirectory()) }
            scanning = false
        }
    }
    fun toBin(f: File) = scope.launch {
        withContext(Dispatchers.IO) { runCatching { AppGraph.bin.delete(f) } }
        gone = gone + f.path
    }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Rounded.CleaningServices, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text("Free up space", style = MaterialTheme.typography.titleLarge)
                Text("Big files, copies, old installers and empty folders.", style = MaterialTheme.typography.bodySmall, color = paper.muted)
            }
        }
        if (!Storage.hasAllFilesAccess()) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OAF needs access to all files to look for things to clear.", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = tap {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
                                )
                            }
                        }
                    }) { Text("Allow access") }
                }
            }
            return@Column
        }
        val r = report
        if (r == null) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (scanning) {
                        CircularProgressIndicator(Modifier.padding(top = 8.dp))
                        Text("Looking through your files", style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    } else {
                        IconTile(Icons.Rounded.Search, size = 52.dp)
                        Text("Find things to clear", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Looks for files over ${humanSize(CleanUp.LARGE_BYTES)}, duplicate copies, old app installers and empty folders.",
                            style = MaterialTheme.typography.bodyMedium, color = paper.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        BigButton("Look for things to clear", { look() }, icon = Icons.Rounded.Search, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            return@Column
        }
        if (r.isEmpty) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Icons.Rounded.CheckCircle, size = 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text("Nothing to clear", style = MaterialTheme.typography.titleMedium)
                            Text("Your storage is tidy.", style = MaterialTheme.typography.bodyMedium, color = paper.muted)
                        }
                    }
                    TonalBigButton("Look again", { look() }, icon = Icons.Rounded.Refresh)
                }
            }
            return@Column
        }

        val large = r.large.filter { it.path !in gone }
        val dupes = r.duplicates.map { d -> d.copy(files = d.files.filter { it.path !in gone }) }.filter { it.files.size > 1 }
        val installers = r.installers.filter { it.path !in gone }
        val empties = r.emptyFolders.filter { it.path !in gone }
        val spare = large.sumOf { it.length() } + dupes.sumOf { it.spare } + installers.sumOf { it.length() }
        val things = large.size + dupes.sumOf { it.files.size - 1 } + installers.size + empties.size
        fun where(f: File) = f.parentFile?.name ?: ""

        @Composable
        fun FileLine(f: File, detail: String) {
            if (f.path in gone) return
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KindMark(kindOf(f), f, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    MiddleText(f.name, MaterialTheme.typography.bodyLarge)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = paper.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = tap { onShow(f) }) { Icon(Icons.Rounded.FolderOpen, "Show ${f.name} in its folder", tint = paper.muted) }
                IconButton(onClick = tap { toBin(f) }) { Icon(Icons.Rounded.DeleteOutline, "Move ${f.name} to bin", tint = MaterialTheme.colorScheme.error) }
            }
        }

        @Composable
        fun Group(title: String, note: String, icon: androidx.compose.ui.graphics.vector.ImageVector, badge: String?, content: @Composable ColumnScope.() -> Unit) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Row(
                        Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconTile(icon, size = 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(note, style = MaterialTheme.typography.bodySmall, color = paper.muted)
                        }
                        if (badge != null) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                                Text(badge, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    content()
                }
            }
        }

        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(Icons.Rounded.CleaningServices, container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f), tint = MaterialTheme.colorScheme.onPrimaryContainer, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            spare > 0 -> "Up to ${humanSize(spare)} can be freed"
                            empties.isNotEmpty() -> "${empties.size} empty folder${if (empties.size == 1) "" else "s"} to tidy"
                            else -> "Nothing more to clear"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        if (things > 0) "$things suggestion${if (things == 1) "" else "s"} below. Nothing is deleted until you say so." else "Everything found has been handled.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                    )
                }
            }
        }

        if (large.isNotEmpty()) {
            Group("Big files", "Over ${humanSize(CleanUp.LARGE_BYTES)}, biggest first.", Icons.Rounded.Description, humanSize(large.sumOf { it.length() })) {
                large.forEach { FileLine(it, "${humanSize(it.length())} · in ${where(it)}") }
            }
        }
        if (dupes.isNotEmpty()) {
            Group("Copies of the same file", "${humanSize(dupes.sumOf { it.spare })} spare. The oldest copy of each is kept.", Icons.Rounded.ContentCopy, "${dupes.size}") {
                dupes.take(30).forEach { d ->
                    Text(
                        "${d.files.size} copies of ${d.files[0].name} · ${humanSize(d.size)} each",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    )
                    Text(
                        "Keeping the one in ${where(d.files[0])}",
                        style = MaterialTheme.typography.bodySmall, color = paper.muted, modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    d.files.drop(1).forEach { FileLine(it, "Copy in ${it.parent}") }
                }
            }
        }
        if (installers.isNotEmpty()) {
            Group("Old app installers", "Installers over 30 days old. Apps already installed don't need them.", Icons.Rounded.Description, humanSize(installers.sumOf { it.length() })) {
                installers.forEach { FileLine(it, "${humanSize(it.length())} · in ${where(it)}") }
            }
        }
        if (empties.isNotEmpty()) {
            val rootPath = android.os.Environment.getExternalStorageDirectory().path
            Group("Empty folders", "${empties.size} folder${if (empties.size == 1) "" else "s"} with nothing in them.", Icons.Rounded.FolderOpen, "${empties.size}") {
                empties.take(10).forEach {
                    Text(
                        it.path.removePrefix(rootPath), style = MaterialTheme.typography.bodySmall, color = paper.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                if (empties.size > 10) Text("and ${empties.size - 10} more", style = MaterialTheme.typography.bodySmall, color = paper.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                TextButton(
                    onClick = tap { checked = empties.map { it.path }.toSet(); pickEmpty = true },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remove empty folders")
                }
            }
            if (pickEmpty) {
                val choices = empties
                AlertDialog(
                    onDismissRequest = { pickEmpty = false },
                    title = {
                        Text(if (checked.isEmpty()) "Remove empty folders?" else "Remove ${checked.size} empty folder${if (checked.size == 1) "" else "s"}?")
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
                                }
                            },
                        ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(onClick = tap { pickEmpty = false }) { Text("Cancel") } },
                )
            }
        }
        TonalBigButton("Look again", { look() }, icon = Icons.Rounded.Refresh)
    }
}
