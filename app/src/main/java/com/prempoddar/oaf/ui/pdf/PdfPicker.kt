package com.prempoddar.oaf.ui.pdf

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.ui.browser.humanSize
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * OAF's own picker: folders and files, starting in Downloads, with no Android file picker in
 * between. [pdfOnly] keeps it to PDFs for the PDF tools; [multiple] collects several files.
 * Typing searches the folder being shown and everything under it.
 */
@Composable
fun OafPicker(
    title: String,
    multiple: Boolean,
    pdfOnly: Boolean = false,
    start: File? = null,
    onCancel: () -> Unit,
    onDone: (List<File>) -> Unit,
) {
    val root = remember { Environment.getExternalStorageDirectory() }
    val first = remember {
        start?.takeIf { it.isDirectory }
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).takeIf { it.isDirectory }
            ?: root
    }
    var dir by remember { mutableStateOf(first) }
    var query by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<File>?>(null) }
    var searching by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<File>() }
    val canGoUp = dir != root && dir.path.startsWith(root.path + "/")

    LaunchedEffect(dir, query, pdfOnly) {
        files = null
        searching = query.isNotBlank()
        files = withContext(Dispatchers.IO) {
            if (query.isBlank()) {
                dir.listFiles()?.filter { !it.name.startsWith(".") && (it.isDirectory || !pdfOnly || it.extension.equals("pdf", true)) }
                    ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            } else {
                val q = query.trim()
                dir.walkTopDown().onEnter { !it.name.startsWith(".") || it == dir }.maxDepth(8)
                    .filter { it.isFile && it.name.contains(q, true) && (!pdfOnly || it.extension.equals("pdf", true)) }
                    .take(200).toList()
            }
        }
        searching = false
    }
    BackHandler { if (canGoUp && query.isBlank()) dir = dir.parentFile ?: root else if (query.isNotBlank()) query = "" else onCancel() }

    ExpressiveScaffold(
        title, onBack = onCancel,
        bottomBar = {
            if (multiple) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                BigButton(
                    if (picked.isEmpty()) "Add files" else "Add ${picked.size} file${if (picked.size == 1) "" else "s"}",
                    onClick = { onDone(picked.toList()) },
                    modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                    enabled = picked.isNotEmpty(),
                )
            }
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                PillTextField(
                    query, { query = it }, "Search ${if (pdfOnly) "PDFs" else "files"} in ${dir.name}",
                    Modifier.padding(horizontal = 16.dp), leading = Icons.Rounded.Search,
                )
            }
            if (canGoUp && query.isBlank()) item {
                SettingsGroup {
                    SettingsRow("Up", dir.parentFile?.name, Icons.Rounded.ArrowUpward, onClick = { dir = dir.parentFile ?: root }) { Chevron() }
                }
            }
            val list = files
            when {
                list == null -> item {
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.padding(end = 14.dp), strokeWidth = 2.dp)
                        Text(if (searching) "Searching…" else "Looking in ${dir.name}…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                list.isEmpty() -> item {
                    EmptyState(
                        if (query.isBlank()) Icons.Rounded.Folder else Icons.Rounded.Search, if (query.isBlank()) "Nothing here" else "Nothing matches “$query”",
                        if (canGoUp) "Look in another folder." else "Allow access to files to browse the phone.",
                        Modifier.fillMaxWidth(),
                    )
                }
                else -> item {
                    SettingsGroup {
                        list.forEach { f ->
                            if (f.isDirectory) {
                                SettingsRow(f.name, null, Icons.Rounded.Folder, onClick = { dir = f; query = "" }) { Chevron() }
                            } else {
                                val chosen = f in picked
                                SettingsRow(
                                    f.name, humanSize(f.length()), Icons.Rounded.Description,
                                    onClick = { if (multiple) { if (chosen) picked.remove(f) else picked.add(f) } else onDone(listOf(f)) },
                                ) {
                                    if (multiple) Icon(
                                        if (chosen) Icons.Rounded.Check else Icons.Rounded.ChevronRight, if (chosen) "Chosen" else null,
                                        tint = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun Chevron() = Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
