package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.scan.Scanner
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun RecentsScreen(onOpen: (DocSource) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var rowMenu by remember { mutableStateOf<String?>(null) }
    ExpressiveScaffold(
        stringResource(R.string.browser_recents_title), onBack = onBack,
        actions = {
            if (settings.recents.isNotEmpty()) Box {
                IconButton(onClick = tap { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.browser_more_options)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_clear_all)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = tap { menu = false; scope.launch { AppGraph.prefs.update { it.copy(recents = emptyList()) } } },
                    )
                }
            }
        },
    ) { pad ->
        if (settings.recents.isEmpty()) {
            EmptyState(
                Icons.Rounded.History, stringResource(R.string.browser_no_recent_files), stringResource(R.string.browser_recent_files_subtitle),
                Modifier.fillMaxSize().padding(pad),
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp)) {
                item {
                    SettingsGroup {
                        settings.recents.forEach { r ->
                            val kind = runCatching { FileKind.valueOf(r.kind) }.getOrDefault(FileKind.UNKNOWN)
                            Box {
                                SettingsRow(
                                    r.name, stringResource(kind.labelRes), Icons.Rounded.History,
                                    onClick = {
                                        val uri = Uri.parse(r.uri)
                                        val file = if (uri.scheme == "file") uri.path?.let(::File) else null
                                        onOpen(file?.let(DocSource::fromFile) ?: DocSource.fromUri(context, uri))
                                    },
                                    onLongClick = { rowMenu = r.uri },
                                ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                DropdownMenu(rowMenu == r.uri, onDismissRequest = { rowMenu = null }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.browser_remove_from_recents)) },
                                        leadingIcon = { Icon(Icons.Rounded.Close, null) },
                                        onClick = tap {
                                            rowMenu = null
                                            scope.launch { AppGraph.prefs.update { st -> st.copy(recents = st.recents.filter { it.uri != r.uri }) } }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Opened from the Scan launcher shortcut: starts Android's document scanner straight away. */
@Composable
fun ScanShortcutScreen(onOpen: (DocSource) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scan = Scanner.rememberScan { uri ->
        if (uri == null) {
            Toast.makeText(context, R.string.browser_scanner_unavailable, Toast.LENGTH_LONG).show()
            onDone()
        } else onOpen(DocSource.fromUri(context, uri, "application/pdf"))
    }
    LaunchedEffect(Unit) { scan() }
    BackHandler(onBack = onDone)
    ExpressiveScaffold(stringResource(R.string.browser_scan_document), onBack = onDone) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text(stringResource(R.string.browser_opening_scanner), modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}
