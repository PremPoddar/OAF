package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R

import com.prempoddar.oaf.data.gridAt
import com.prempoddar.oaf.data.gridFor
import com.prempoddar.oaf.data.sortFor
import com.prempoddar.oaf.data.sortedAt
import com.prempoddar.oaf.ui.design.tap
import android.content.Context
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.PillTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Category(val label: String, @androidx.annotation.StringRes val labelRes: Int, val grid: Boolean) {
    IMAGES("Images", R.string.browser_category_images, true), VIDEOS("Videos", R.string.browser_category_videos, true), AUDIO("Audio", R.string.browser_category_audio, false),
    DOCUMENTS("Documents", R.string.browser_category_documents, false), ARCHIVES("Archives", R.string.browser_category_archives, false), APKS("APKs", R.string.browser_category_apks, false),
}

private val documentMimes = listOf(
    "application/pdf", "application/msword", "application/vnd.%", "application/rtf", "application/epub+zip",
    "text/plain", "text/csv", "text/markdown", "text/html", "application/json",
)
private val apkExts = listOf("apk", "apks", "xapk", "apkm")
private val archiveExts = listOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz")

/**
 * Every file of one kind on the phone, straight from Android's media index: names, sizes and
 * dates come with the query, so nothing on disk is touched until a thumbnail is drawn.
 */
fun queryCategory(context: Context, category: Category): List<Entry> {
    val files = MediaStore.Files.getContentUri("external")
    val col = MediaStore.Files.FileColumns.MIME_TYPE
    val data = MediaStore.Files.FileColumns.DATA
    val (selection, args) = when (category) {
        Category.IMAGES -> "$col LIKE ?" to arrayOf("image/%")
        Category.VIDEOS -> "$col LIKE ?" to arrayOf("video/%")
        Category.AUDIO -> "$col LIKE ?" to arrayOf("audio/%")
        Category.DOCUMENTS -> documentMimes.joinToString(" OR ") { "$col LIKE ?" } to documentMimes.toTypedArray()
        Category.ARCHIVES -> archiveExts.joinToString(" OR ") { "$data LIKE ?" } to archiveExts.map { "%.$it" }.toTypedArray()
        // Single apps and split-app bundles from any store or backup tool.
        Category.APKS -> apkExts.joinToString(" OR ") { "$data LIKE ?" } to apkExts.map { "%.$it" }.toTypedArray()
    }
    val projection = arrayOf(MediaStore.Files.FileColumns._ID, data, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED)
    val thumbs = category == Category.IMAGES || category == Category.VIDEOS || category == Category.AUDIO
    val out = ArrayList<Entry>()
    runCatching {
        context.contentResolver.query(files, projection, selection, args, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(1) ?: continue
                val f = File(path)
                out += Entry(
                    f, kindOf(f), c.getLong(2), c.getLong(3) * 1000, 0,
                    if (thumbs) android.content.ContentUris.withAppendedId(files, c.getLong(0)) else null,
                )
            }
        }
    }
    return out
}

@Composable
fun CategoryScreen(category: Category, onOpen: (DocSource) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.common_undo)
    fun tell(message: String, undo: (() -> Unit)? = null) {
        scope.launch {
            val result = snackbar.showSnackbar(
                message,
                actionLabel = if (undo != null) undoLabel else null,
                duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }
    val settings by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    val changes by AppGraph.clipboard.changes.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<File>() }
    var sheet by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var batch by remember { mutableStateOf<List<File>?>(null) }
    var details by remember { mutableStateOf<File?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    // New downloads are indexed while this screen is in the background; re-read them on return.
    LifecycleResumeEffect(Unit) { reload++; onPauseOrDispose { } }
    BackHandler(selected.isNotEmpty() || query != null) { if (selected.isNotEmpty()) selected.clear() else query = null }

    val place = "category:${category.name}"
    val grid = settings.gridFor(place, category.grid)
    val all by produceState<List<Entry>?>(null, changes, settings.showHidden, reload) {
        value = withContext(Dispatchers.IO) {
            queryCategory(context, category).filter { settings.showHidden || !it.file.path.contains("/.") }
        }
    }
    val (sortBy, sortDown) = settings.sortFor(place)
    val list = remember(all, query, sortBy, sortDown) {
        all?.let { l ->
            val q = query?.trim()?.lowercase()
            val filtered = if (q.isNullOrEmpty()) l else l.filter { it.file.name.lowercase().contains(q) }
            sortEntries(filtered, sortBy, false, sortDown)
        }
    }
    val selecting = selected.isNotEmpty()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    IconButton(onClick = tap { selected.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.browser_clear_selection)) }
                    Text(pluralStringResource(R.plurals.browser_selected_count, selected.size, selected.size), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = tap { list?.forEach { if (it.file !in selected) selected.add(it.file) } }) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.browser_select_all)) }
                } else {
                    IconButton(onClick = tap(onBack)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(category.labelRes), style = MaterialTheme.typography.titleLarge)
                        list?.let { l -> Text(pluralStringResource(R.plurals.browser_file_count_size, l.size, l.size, humanSize(l.sumOf { it.size })), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    IconButton(onClick = tap { reload++ }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.common_refresh)) }
                    IconButton(onClick = tap { query = if (query == null) "" else null }) { Icon(if (query == null) Icons.Rounded.Search else Icons.Rounded.SearchOff, stringResource(R.string.common_search)) }
                    IconButton(onClick = tap { sheet = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.browser_sort_and_view)) }
                }
            }
            if (query != null && !selecting) PillTextField(query!!, { query = it }, stringResource(R.string.browser_search_category, stringResource(category.labelRes).lowercase(java.util.Locale.ROOT)), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), leading = Icons.Rounded.Search)
            when {
                list == null -> Box(Modifier.weight(1f))
                list.isEmpty() -> EmptyState(categoryIcon(category), stringResource(R.string.browser_no_category_found, stringResource(category.labelRes).lowercase(java.util.Locale.ROOT)), null, Modifier.weight(1f).fillMaxWidth())
                else -> LazyVerticalGrid(
                    columns = if (grid) GridCells.Adaptive(112.dp) else GridCells.Adaptive(360.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = if (grid) 12.dp else 0.dp, end = if (grid) 12.dp else 0.dp, bottom = 120.dp),
                ) {
                    sectioned(list, sortBy, foldersFirst = false) { e ->
                        val isSel = e.file in selected
                        val click = { if (selecting) { if (isSel) selected.remove(e.file) else selected.add(e.file) } else { AppGraph.browsing = list.filter { !it.isDir }.map { it.file }; onOpen(DocSource.fromFile(e.file)) }; Unit }
                        val long = { if (isSel) selected.remove(e.file) else selected.add(e.file); Unit }
                        if (grid) FileCell(e, isSel, click, long) else FileRow(e, isSel, selecting, click, long, extra = e.file.parentFile?.name)
                    }
                }
            }
            if (selecting) SelectionBar(selected.toList(), onDone = { selected.clear() }, onRename = { renaming = it }, onBatchRename = { batch = it }, onDetails = { details = it }, onMessage = ::tell)
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
        )
        if (!selecting) Box(Modifier.align(Alignment.BottomCenter)) { ClipAndJobBar(pasteInto = null) }
    }

    if (sheet) SortSheet(
        sortBy, sortDown, settings.foldersFirst, settings.showHidden, grid,
        onSort = { s, d -> scope.launch { AppGraph.prefs.update { it.sortedAt(place, s, d) } } },
        onFoldersFirst = { v -> scope.launch { AppGraph.prefs.update { it.copy(foldersFirst = v) } } },
        onHidden = { v -> scope.launch { AppGraph.prefs.update { it.copy(showHidden = v) } } },
        onGrid = { v -> scope.launch { AppGraph.prefs.update { it.gridAt(place, v) } } },
        onDismiss = { sheet = false },
    )
    renaming?.let { f -> RenameDialog(f, onDismiss = { renaming = null }) { name -> renaming = null; if (AppGraph.clipboard.run(context.getString(R.string.browser_renaming_job), toast(context), context = context) { FileOps.rename(f, name) }) selected.clear() } }
    batch?.let { files -> BatchRenameDialog(files, onDismiss = { batch = null }) { p, n -> batch = null; if (AppGraph.clipboard.run(context.getString(R.string.browser_renaming_job), toast(context), context = context) { FileOps.batchRename(files, p, n) }) selected.clear() } } }
    details?.let { DetailsSheet(it, onDismiss = { details = null }) }
}

fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.IMAGES -> Icons.Rounded.Image
    Category.VIDEOS -> Icons.Rounded.Movie
    Category.AUDIO -> Icons.Rounded.MusicNote
    Category.DOCUMENTS -> Icons.Rounded.Description
    Category.ARCHIVES -> Icons.Rounded.FolderZip
    Category.APKS -> Icons.Rounded.Android
}
