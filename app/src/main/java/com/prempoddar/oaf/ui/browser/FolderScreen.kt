package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R

import com.prempoddar.oaf.data.sortFor
import com.prempoddar.oaf.data.sortedAt
import com.prempoddar.oaf.data.gridFor
import com.prempoddar.oaf.data.gridAt
import com.prempoddar.oaf.ui.design.tap
import androidx.activity.compose.BackHandler
import android.os.FileObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.data.SearchDate
import com.prempoddar.oaf.data.SearchFilter
import com.prempoddar.oaf.data.SearchSize
import com.prempoddar.oaf.data.SearchType
import com.prempoddar.oaf.data.SortBy
import com.prempoddar.oaf.data.addRecentSearch
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.PillTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun sortEntries(list: List<Entry>, sort: SortBy, foldersFirst: Boolean, descending: Boolean = false): List<Entry> {
    val name = compareBy<Entry, String>(NaturalOrder) { it.file.name }
    val field: Comparator<Entry> = when (sort) {
        SortBy.NAME -> name
        SortBy.DATE -> compareBy<Entry> { it.modified }.then(name)
        SortBy.SIZE -> compareBy<Entry> { it.size }.then(name)
        // By extension, so all the PDFs sit together, then all the JPGs, and so on.
        SortBy.TYPE -> compareBy<Entry, String>(String.CASE_INSENSITIVE_ORDER) { if (it.isDir) "" else it.file.extension }.then(name)
    }
    val ordered = if (descending) field.reversed() else field
    return list.sortedWith(if (foldersFirst) compareBy<Entry> { !it.isDir }.then(ordered) else ordered)
}

/** What one search found, kept together so a refresh can't split the hits from their snippets. */
private data class SearchFound(val entries: List<Entry>, val snippets: Map<String, String>)

/** Updates from a running inside-files search, handed over to the screen's thread. */
private sealed interface SearchEvent {
    class Hit(val hit: com.prempoddar.oaf.files.ContentSearch.Hit) : SearchEvent
    class Progress(val looked: Int, val total: Int) : SearchEvent
    class Done(val hits: List<com.prempoddar.oaf.files.ContentSearch.Hit>) : SearchEvent
}

/** Names as people read them: "file 2" before "file 10", ignoring case. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i; val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0'); val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}

/** Where each folder was left, so coming back to it lands on the same files. */
private object FolderScroll {
    private val at = HashMap<String, Pair<Int, Int>>()
    fun get(path: String) = at[path]
    fun put(path: String, index: Int, offset: Int) { at[path] = index to offset }
}

/**
 * One folder: list or grid, sorting, hidden files, search inside it (and below), selection with
 * copy/cut/share/delete/rename/compress, paste, and new files and folders.
 */
@Composable
fun FolderScreen(start: File, startSearch: Boolean = false, focus: String? = null, onOpen: (DocSource) -> Unit, onBack: () -> Unit) {
    // Opened to point out one file: scroll to it once, and light it up for a moment.
    var pointOut by rememberSaveable { mutableStateOf(focus) }
    var lit by remember { mutableStateOf<String?>(null) }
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
    var path by rememberSaveable { mutableStateOf(start.path) }
    // Start each folder at the spot it was left, before the first frame, so coming back never
    // flashes the top of the folder on the way.
    val gridState = androidx.compose.runtime.key(path) {
        val saved = if (pointOut == null) FolderScroll.get(path) else null
        androidx.compose.foundation.lazy.grid.rememberLazyGridState(saved?.first ?: 0, saved?.second ?: 0)
    }
    val dir = File(path)
    var query by rememberSaveable { mutableStateOf(if (startSearch) "" else null as String?) }
    val selected = remember { mutableStateListOf<File>() }
    var sheet by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var newItem by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var batch by remember { mutableStateOf<List<File>?>(null) }
    var details by remember { mutableStateOf<File?>(null) }
    var tick by remember { mutableStateOf(0) }
    // The folder changes while it is open: new files, renames and deletions show up on their own.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val fsEvents = remember(dir.path) { Channel<Unit>(Channel.CONFLATED) }
    DisposableEffect(dir.path) {
        // Not every event: reading the folder (listing it, opening previews) also fires OPEN and
        // ACCESS, which would keep the refresh running forever. Only changes to its contents do.
        val watching = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MODIFY or FileObserver.ATTRIB or
            FileObserver.MOVED_FROM or FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF
        val observer = object : FileObserver(dir, watching) {
            override fun onEvent(event: Int, name: String?) { fsEvents.trySend(Unit) }
        }
        observer.startWatching()
        onDispose { observer.stopWatching() }
    }
    LaunchedEffect(dir.path) {
        // A copy or a delete fires many events; one refresh after the burst is enough.
        for (event in fsEvents) {
            delay(200)
            tick++
        }
    }
    LaunchedEffect(dir.path, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            tick++
            while (true) {
                // FileObserver reports changes as they happen; this is only a slow
                // safety net, since each refresh re-stats every child of the folder.
                delay(10_000)
                tick++
            }
        }
    }
    val root = remember { Storage.roots(context).firstOrNull { start.path.startsWith(it.dir.path) } }

    fun go(f: File) { path = f.path; selected.clear(); query = null }
    fun up(): Boolean {
        val parent = dir.parentFile ?: return false
        if (root == null || !parent.path.startsWith(root.dir.path)) return false
        go(parent); return true
    }
    BackHandler {
        when {
            selected.isNotEmpty() -> selected.clear()
            query != null -> query = null
            dir.path != start.path && up() -> Unit
            else -> onBack()
        }
    }

    // Searching waits for a pause in typing, then looks through this folder and everything below.
    var debounced by remember { mutableStateOf(query) }
    // Names (quick) or the words inside files (slower, so it waits a little longer).
    var inside by rememberSaveable { mutableStateOf(false) }
    var filter by remember { mutableStateOf(SearchFilter()) }
    LaunchedEffect(query, inside) { if (query.isNullOrBlank()) debounced = query else { delay(if (inside) 600 else 250); debounced = query } }
    // Opening search puts the caret in the field and raises the keyboard, ready to type.
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(query != null) {
        if (query != null) {
            delay(100)
            runCatching { searchFocus.requestFocus() }
            keyboard?.show()
        } else {
            filter = SearchFilter()
            keyboard?.hide()
        }
    }

    val grid = settings.gridFor(path)
    val (sortBy, sortDown) = settings.sortFor("folders")
    // The folder's own list, kept current by file events and the slow refresh. Not keyed on the
    // search, so a running search is never restarted by a refresh.
    var live by remember { mutableStateOf<List<Entry>?>(null) }
    // Which folder [live] belongs to; a change of folder hides the old list until the new one is in.
    var liveFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(path, settings.showHidden, sortBy, sortDown, settings.foldersFirst, changes, tick) {
        live = withContext(Dispatchers.IO) {
            val files = dir.listFiles()?.toList().orEmpty()
            sortEntries(files.filter { settings.showHidden || !it.name.startsWith(".") }.map(::entryOf), sortBy, settings.foldersFirst, sortDown)
        }
        liveFor = path
    }
    // One run per query: results survive refreshes, and a big folder is walked only once.
    var found by remember { mutableStateOf<SearchFound?>(null) }
    var searchingFor by remember { mutableStateOf<String?>(null) }
    var searchProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(path, debounced, inside, settings.showHidden, sortBy, sortDown, settings.foldersFirst) {
        val raw = debounced?.trim().orEmpty()
        val q = raw.lowercase(java.util.Locale.ROOT)
        if (q.isEmpty()) { found = null; searchingFor = null; searchProgress = null; return@LaunchedEffect }
        found = null
        searchingFor = q
        searchProgress = null
        var running: Job? = null
        try {
            if (inside) {
                val events = Channel<SearchEvent>(Channel.UNLIMITED)
                val hitEntries = ArrayList<Entry>()
                val hitSnippets = HashMap<String, String>()
                var complete: SearchFound? = null
                fun apply(e: SearchEvent) {
                    when (e) {
                        is SearchEvent.Hit -> {
                            hitEntries += entryOf(e.hit.file)
                            hitSnippets[e.hit.file.path] = e.hit.snippet
                            found = SearchFound(hitEntries.toList(), hitSnippets.toMap())
                        }
                        is SearchEvent.Progress -> searchProgress = e.looked to e.total
                        is SearchEvent.Done -> complete = SearchFound(e.hits.map { entryOf(it.file) }, e.hits.associate { it.file.path to it.snippet })
                    }
                }
                val job = launch {
                    try {
                        val hits = com.prempoddar.oaf.files.ContentSearch.search(
                            dir, q, settings.showHidden,
                            onHit = { events.trySend(SearchEvent.Hit(it)) },
                            onProgress = { looked, total -> events.trySend(SearchEvent.Progress(looked, total)) },
                        )
                        events.trySend(SearchEvent.Done(hits))
                    } finally {
                        events.close()
                    }
                }
                running = job
                searchJob = job
                try {
                    for (e in events) apply(e)
                } finally {
                    while (true) apply(events.tryReceive().getOrNull() ?: break)
                }
                complete?.let { found = it }
            } else {
                withContext(Dispatchers.IO) {
                    val matches = ArrayList<File>()
                    var seen = 0
                    for (f in dir.walkTopDown().onEnter { settings.showHidden || !it.name.startsWith(".") || it == dir }.maxDepth(12)) {
                        if (++seen % 200 == 0) ensureActive()
                        if (f == dir) continue
                        // onEnter only stops descending into hidden folders; hidden files
                        // inside ordinary folders still have to be kept out here.
                        if (!settings.showHidden && f.name.startsWith(".")) continue
                        if (!f.name.lowercase(java.util.Locale.ROOT).contains(q)) continue
                        matches += f
                        if (matches.size % 25 == 0) found = SearchFound(matches.map(::entryOf), emptyMap())
                        if (matches.size >= 1000) break
                    }
                    found = SearchFound(sortEntries(matches.map(::entryOf), sortBy, settings.foldersFirst, sortDown), emptyMap())
                }
            }
            runCatching { AppGraph.prefs.update { st -> st.copy(recentSearches = addRecentSearch(st.recentSearches, raw)) } }
        } finally {
            if (searchingFor == q) { searchingFor = null; searchProgress = null }
            if (searchJob === running) searchJob = null
        }
    }
    val querying = !debounced.isNullOrBlank()
    val allEntries = if (querying) found?.entries else live?.takeIf { liveFor == path }
    val now = remember(filter, allEntries) { System.currentTimeMillis() }
    val entries = if (querying) allEntries?.filter { filter.matches(it.kind, it.size, it.modified, now) } else allEntries
    val snippets = if (querying) found?.snippets.orEmpty() else emptyMap()
    val list = entries
    // Keep the folder's latest position, so the next visit can start there.
    LaunchedEffect(path) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> FolderScroll.put(path, index, offset) }
    }
    LaunchedEffect(entries, pointOut) {
        val name = pointOut ?: return@LaunchedEffect
        val at = entries?.indexOfFirst { it.file.name == name } ?: return@LaunchedEffect
        pointOut = null
        if (at < 0) return@LaunchedEffect
        gridState.animateScrollToItem(sectionedIndexOf(entries, at, sortBy, settings.foldersFirst, marked = snippets.isEmpty()))
        lit = name
        kotlinx.coroutines.delay(1800)
        lit = null
    }
    val selecting = selected.isNotEmpty()
    val isFav = path in settings.favourites

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar: selection mode or folder title.
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    IconButton(onClick = tap { selected.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.browser_clear_selection)) }
                    Text(pluralStringResource(R.plurals.browser_selected_count, selected.size, selected.size), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = tap { list?.forEach { if (it.file !in selected) selected.add(it.file) } }) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.browser_select_all)) }
                } else {
                    IconButton(onClick = tap { if (dir.path == start.path || !up()) onBack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                    Column(Modifier.weight(1f)) {
                        Text(if (root?.dir?.path == dir.path) (root.labelRes?.let { stringResource(it) } ?: root.label) else dir.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        list?.let { Text(if (query.isNullOrBlank()) pluralStringResource(R.plurals.browser_items_count, it.size, it.size) else pluralStringResource(R.plurals.browser_found_count, it.size, it.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    IconButton(onClick = tap { query = if (query == null) "" else null }) { Icon(if (query == null) Icons.Rounded.Search else Icons.Rounded.SearchOff, if (query == null) stringResource(R.string.common_search) else stringResource(R.string.browser_stop_searching)) }
                    IconButton(onClick = tap { sheet = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.browser_sort_and_view)) }
                    Box {
                        IconButton(onClick = tap { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            // Every item carries an icon, so the labels all line up.
                            DropdownMenuItem(text = { Text(stringResource(R.string.browser_new_folder_or_file)) }, leadingIcon = { Icon(Icons.Rounded.Add, null) }, onClick = tap { menu = false; newItem = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.browser_select_all)) }, leadingIcon = { Icon(Icons.Rounded.SelectAll, null) }, onClick = tap { menu = false; list?.forEach { if (it.file !in selected) selected.add(it.file) } })
                            DropdownMenuItem(
                                text = { Text(if (isFav) stringResource(R.string.browser_remove_favourites) else stringResource(R.string.browser_add_favourites)) },
                                leadingIcon = { Icon(if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder, null) },
                                onClick = tap { menu = false; scope.launch { AppGraph.prefs.update { s -> s.copy(favourites = if (isFav) s.favourites - path else s.favourites + path) } } },
                            )
                            DropdownMenuItem(
                                text = { Text(if (settings.showHidden) stringResource(R.string.browser_hide_hidden) else stringResource(R.string.browser_show_hidden)) },
                                leadingIcon = { Icon(if (settings.showHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) },
                                onClick = tap {
                                    menu = false; scope.launch { AppGraph.prefs.update { it.copy(showHidden = !it.showHidden) } }
                                },
                            )
                            DropdownMenuItem(text = { Text(stringResource(R.string.browser_folder_details)) }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = tap { menu = false; details = dir })
                        }
                    }
                }
            }
            if (query != null && !selecting) {
                val searchIn = if (root != null && root.dir.path == dir.path) (root.labelRes?.let { stringResource(it) } ?: root.label) else dir.name.ifEmpty { stringResource(R.string.browser_storage_fallback) }
                PillTextField(query!!, { query = it }, stringResource(R.string.browser_search_in, searchIn), Modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(searchFocus), leading = Icons.Rounded.Search)
                com.prempoddar.oaf.ui.design.ChoiceChips(listOf(false to stringResource(R.string.browser_names_label), true to stringResource(R.string.browser_inside_files)), inside, { inside = it }, Modifier.padding(horizontal = 16.dp))
                SearchFilterBar(filter, { filter = it })
                if (query.isNullOrBlank() && settings.recentSearches.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.browser_recent_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        settings.recentSearches.forEach { q ->
                            AssistChip(onClick = tap { query = q }, label = { Text(q, maxLines = 1) })
                        }
                    }
                }
                if (!query.isNullOrBlank() && (searchingFor != null || query != debounced)) {
                    if (inside && searchingFor != null) {
                        val p = searchProgress
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (p == null) stringResource(R.string.browser_looking_in_files) else stringResource(R.string.browser_looking_in_count, p.first, p.second),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                androidx.compose.material3.LinearProgressIndicator(
                                    progress = { if (p == null || p.second == 0) 0f else p.first.toFloat() / p.second },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                            }
                            androidx.compose.material3.TextButton(onClick = tap { searchJob?.cancel(); searchingFor = null; searchProgress = null }) { Text(stringResource(R.string.common_stop)) }
                        }
                    } else {
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                }
            }
            if (root != null) Breadcrumbs(dir, root) { go(it) }

            when {
                list == null -> Box(Modifier.weight(1f).fillMaxWidth())
                list.isEmpty() -> {
                    val filteredOut = querying && filter.active && found?.entries?.isNotEmpty() == true
                    EmptyState(
                        if (query.isNullOrBlank()) Icons.Rounded.FolderOpen else Icons.Rounded.SearchOff,
                        if (query.isNullOrBlank()) stringResource(R.string.browser_empty_folder) else if (filteredOut) stringResource(R.string.browser_no_filter_results) else stringResource(R.string.browser_nothing_matches, query.orEmpty()),
                        when {
                            query.isNullOrBlank() -> stringResource(R.string.browser_empty_folder_subtitle)
                            filteredOut -> stringResource(R.string.browser_filtered_subtitle)
                            inside -> stringResource(R.string.browser_inside_subtitle)
                            else -> stringResource(R.string.browser_search_subtitle)
                        },
                        Modifier.weight(1f).fillMaxWidth(),
                    )
                }
                else -> LazyVerticalGrid(
                    state = gridState,
                    columns = if (grid) GridCells.Adaptive(112.dp) else GridCells.Adaptive(360.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = if (grid) 12.dp else 0.dp, end = if (grid) 12.dp else 0.dp, top = 4.dp, bottom = 120.dp),
                ) {
                    sectioned(list, sortBy, settings.foldersFirst, marked = snippets.isEmpty()) { e ->
                        val isSel = e.file in selected || e.file.name == lit
                        val click: () -> Unit = {
                            when {
                                selecting -> { if (isSel) selected.remove(e.file) else selected.add(e.file) }
                                e.isDir -> go(e.file)
                                else -> { AppGraph.browsing = list.filter { !it.isDir }.map { it.file }; onOpen(DocSource.fromFile(e.file)) }
                            }
                        }
                        val long: () -> Unit = { if (isSel) selected.remove(e.file) else selected.add(e.file) }
                        if (grid) FileCell(e, isSel, click, long)
                        else FileRow(e, isSel, selecting, click, long, extra = snippets[e.file.path] ?: if (!query.isNullOrBlank()) e.file.parentFile?.name else null) {
                            if (e.isDir) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (selecting) SelectionBar(
                selected.toList(), onDone = { selected.clear() },
                onRename = { renaming = it }, onBatchRename = { batch = it }, onDetails = { details = it },
                onMessage = ::tell,
            )
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
        )

        if (!selecting) Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
            val clip by AppGraph.clipboard.clip.collectAsStateWithLifecycle()
            val job by AppGraph.clipboard.job.collectAsStateWithLifecycle()
            if (clip == null && job == null) {
                ExtendedFloatingActionButton(
                    onClick = tap { newItem = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text(stringResource(R.string.browser_new_action)) },
                    modifier = Modifier.navigationBarsPadding().padding(20.dp),
                )
            }
            ClipAndJobBar(pasteInto = if (query.isNullOrBlank()) dir else null)
        }
    }

    if (sheet) SortSheet(
        sortBy, sortDown, settings.foldersFirst, settings.showHidden, grid,
        onSort = { s, d -> scope.launch { AppGraph.prefs.update { it.sortedAt("folders", s, d) } } },
        onFoldersFirst = { v -> scope.launch { AppGraph.prefs.update { it.copy(foldersFirst = v) } } },
        onHidden = { v -> scope.launch { AppGraph.prefs.update { it.copy(showHidden = v) } } },
        onGrid = { v -> scope.launch { AppGraph.prefs.update { it.gridAt(path, v) } } },
        onDismiss = { sheet = false },
    )
    if (newItem) NewItemDialog(dir, onDismiss = { newItem = false }) { name, folder ->
        newItem = false
        AppGraph.clipboard.run(context.getString(if (folder) R.string.browser_creating_folder else R.string.browser_creating_file), toast(context), context = context) {
            if (folder) FileOps.newFolder(dir, name) else FileOps.newFile(dir, name)
        }
    }
    renaming?.let { f ->
        RenameDialog(f, onDismiss = { renaming = null }) { name ->
            renaming = null
            if (AppGraph.clipboard.run(context.getString(R.string.browser_renaming_job), toast(context), context = context) { FileOps.rename(f, name) }) selected.clear()
        }
    }
    batch?.let { files ->
        BatchRenameDialog(files, onDismiss = { batch = null }) { pattern, first ->
            batch = null
            if (AppGraph.clipboard.run(context.getString(R.string.browser_renaming_job), toast(context), context = context) { FileOps.batchRename(files, pattern, first) }) selected.clear()
        }
    }
    details?.let { DetailsSheet(it, onDismiss = { details = null }) }
}

@Composable
private fun SearchFilterBar(filter: SearchFilter, onChange: (SearchFilter) -> Unit) {
    val types = mutableListOf<Pair<String, SearchType?>>(stringResource(R.string.browser_any_type) to null)
    for (t in SearchType.entries) types += stringResource(t.labelRes) to t
    val dates = mutableListOf<Pair<String, SearchDate>>()
    for (d in SearchDate.entries) dates += stringResource(d.labelRes) to d
    val sizes = mutableListOf<Pair<String, SearchSize>>()
    for (s in SearchSize.entries) sizes += stringResource(s.labelRes) to s
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterMenuChip(if (filter.type != null) stringResource(filter.type!!.labelRes) else stringResource(R.string.common_type), filter.type != null, types) { t -> onChange(filter.copy(type = t)) }
        FilterMenuChip(if (filter.date != SearchDate.ANY) stringResource(filter.date.labelRes) else stringResource(R.string.common_date), filter.date != SearchDate.ANY, dates) { d -> onChange(filter.copy(date = d)) }
        FilterMenuChip(if (filter.size != SearchSize.ANY) stringResource(filter.size.labelRes) else stringResource(R.string.common_size), filter.size != SearchSize.ANY, sizes) { s -> onChange(filter.copy(size = s)) }
        if (filter.active) AssistChip(onClick = tap { onChange(SearchFilter()) }, label = { Text(stringResource(R.string.browser_clear_action)) })
    }
}

@Composable
private fun <T> FilterMenuChip(label: String, selected: Boolean, options: List<Pair<String, T>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = selected, onClick = tap { open = true }, label = { Text(label, maxLines = 1) })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { (text, value) ->
                DropdownMenuItem(text = { Text(text) }, onClick = tap { open = false; onPick(value) })
            }
        }
    }
}

@Composable
private fun Breadcrumbs(dir: File, root: Root, onGo: (File) -> Unit) {
    val parts = generateSequence(dir) { it.parentFile }.takeWhile { it.path.length >= root.dir.path.length }.toList().reversed()
    val scroll = rememberScrollState()
    LaunchedEffect(dir) { scroll.animateScrollTo(scroll.maxValue) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        parts.forEachIndexed { i, f ->
            if (i > 0) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            AssistChip(onClick = tap { onGo(f) }, label = { Text(if (f == root.dir) (root.labelRes?.let { stringResource(it) } ?: root.label) else f.name, maxLines = 1) })
        }
    }
}
