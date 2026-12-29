package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.platform.LocalConfiguration

import com.prempoddar.oaf.ui.design.tap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import com.prempoddar.oaf.data.SortBy
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.files.Transfer
import com.prempoddar.oaf.ui.CodeStyle
import com.prempoddar.oaf.ui.design.ChoiceChips
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.design.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** A filled, focused text box for a name; the part before the extension starts selected. */
@Composable
fun NameField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, label: String, onDone: () -> Unit, error: String? = null) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    androidx.compose.material3.TextField(
        value, onChange, label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        shape = RoundedCornerShape(20.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
}

private fun selectStem(name: String) = TextFieldValue(name, TextRange(0, name.lastIndexOf('.').takeIf { it > 0 } ?: name.length))

/** The error for a name, as a string resource, or null when the name is fine. */
private fun badName(name: String, dir: File, except: File? = null): Int? = when {
    name.isBlank() -> R.string.browser_enter_name
    name.contains('/') -> R.string.browser_names_no_slash
    name == "." || name == ".." -> R.string.browser_name_cant_use
    File(dir, name.trim()).let { it.exists() && it != except } -> R.string.browser_name_taken
    else -> null
}

@Composable
fun RenameDialog(file: File, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var value by remember { mutableStateOf(selectStem(file.name)) }
    val errorRes = remember(value.text, file) { badName(value.text, file.parentFile!!, except = file) }
    val error = errorRes?.let { stringResource(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_rename)) },
        text = { NameField(value, { value = it }, stringResource(R.string.common_name), onDone = { if (error == null) onRename(value.text.trim()) }, error.takeIf { value.text != file.name }) },
        confirmButton = { TextButton(enabled = error == null && value.text != file.name, onClick = tap { onRename(value.text.trim()) }) { Text(stringResource(R.string.common_rename)) } },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** New folder or new empty file, with the type chosen by chips. */
@Composable
fun NewItemDialog(dir: File, onDismiss: () -> Unit, onCreate: (name: String, folder: Boolean) -> Unit) {
    var folder by remember { mutableStateOf(true) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    val errorRes = remember(value.text, dir) { badName(value.text, dir) }
    val error = errorRes?.let { stringResource(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { androidx.compose.material3.Icon(if (folder) Icons.Rounded.CreateNewFolder else Icons.Rounded.NoteAdd, null) },
        title = { Text(if (folder) stringResource(R.string.browser_new_folder) else stringResource(R.string.browser_new_file)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceChips(listOf(true to stringResource(R.string.browser_folder_label), false to stringResource(R.string.browser_file_label)), folder, { folder = it })
                NameField(value, { value = it }, if (folder) stringResource(R.string.browser_folder_name) else stringResource(R.string.browser_file_name_hint), onDone = { if (error == null) onCreate(value.text.trim(), folder) }, error.takeIf { value.text.isNotEmpty() })
            }
        },
        confirmButton = { TextButton(enabled = error == null, onClick = tap { onCreate(value.text.trim(), folder) }) { Text(stringResource(R.string.common_create)) } },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
fun BatchRenameDialog(files: List<File>, onDismiss: () -> Unit, onRename: (pattern: String, start: Int) -> Unit) {
    var pattern by remember { mutableStateOf(TextFieldValue("* ##", TextRange(0, 4))) }
    var start by remember { mutableStateOf("1") }
    val first = start.toIntOrNull() ?: 1
    val preview = remember(pattern.text, first) { FileOps.batchNames(files, pattern.text, first) }
    val clash = preview.toSet().size != preview.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.browser_rename_items_count, files.size, files.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NameField(pattern, { pattern = it }, stringResource(R.string.browser_pattern_label), onDone = {}, error = if (clash) stringResource(R.string.browser_add_hash_error) else null)
                Text(stringResource(R.string.browser_pattern_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NameField(TextFieldValue(start, TextRange(start.length)), { start = it.text.filter(Char::isDigit).take(6) }, stringResource(R.string.browser_start_at), onDone = {})
                Text(stringResource(R.string.browser_preview_label), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                preview.take(4).zip(files).forEach { (n, f) ->
                    Text(stringResource(R.string.browser_preview_pair, f.name, n), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (files.size > 4) Text(pluralStringResource(R.plurals.browser_and_more_count, files.size - 4, files.size - 4), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = !clash && pattern.text.isNotBlank(), onClick = tap { onRename(pattern.text, first) }) { Text(stringResource(R.string.common_rename)) } },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
fun ConflictDialog(question: Clipboard.Question) {
    var all by remember(question) { mutableStateOf(false) }
    fun answer(r: Transfer.Resolution) = question.answer.complete(r to all)
    AlertDialog(
        onDismissRequest = { answer(Transfer.Resolution.SKIP) },
        title = { Text(stringResource(R.string.browser_conflict_title, question.existing.name)) },
        text = {
            Column {
                Text(stringResource(R.string.browser_conflict_body))
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, { all = it })
                    Text(stringResource(R.string.browser_do_for_every_clash))
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = tap { answer(Transfer.Resolution.SKIP) }) { Text(stringResource(R.string.browser_skip_action)) }
                TextButton(onClick = tap { answer(Transfer.Resolution.KEEP_BOTH) }) { Text(stringResource(R.string.browser_keep_both)) }
                TextButton(onClick = tap { answer(Transfer.Resolution.REPLACE) }) { Text(stringResource(R.string.common_replace)) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SortSheet(sort: SortBy, descending: Boolean, foldersFirst: Boolean, showHidden: Boolean, grid: Boolean, onSort: (SortBy, Boolean) -> Unit, onFoldersFirst: (Boolean) -> Unit, onHidden: (Boolean) -> Unit, onGrid: (Boolean) -> Unit, onDismiss: () -> Unit) {
    // Local copies, updated on tap: the settings flow lags a DataStore write behind, so
    // reading the props back made rapid taps look ignored and act on the previous choice.
    // The sheet is recreated each time it opens, so these start from the saved values.
    var sortNow by remember { mutableStateOf(sort) }
    var descendingNow by remember { mutableStateOf(descending) }
    var foldersFirstNow by remember { mutableStateOf(foldersFirst) }
    var showHiddenNow by remember { mutableStateOf(showHidden) }
    var gridNow by remember { mutableStateOf(grid) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.browser_view_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
            Text(stringResource(R.string.browser_sort_by), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 6.dp))
            // A new field starts in the order people usually want: names A to Z, newest and largest first.
            ChoiceChips(
                listOf(SortBy.NAME to stringResource(R.string.common_name), SortBy.DATE to stringResource(R.string.common_date), SortBy.SIZE to stringResource(R.string.common_size), SortBy.TYPE to stringResource(R.string.common_type)), sortNow,
                { s -> sortNow = s; descendingNow = s == SortBy.DATE || s == SortBy.SIZE; onSort(s, descendingNow) }, Modifier.padding(horizontal = 20.dp),
            )
            Text(stringResource(R.string.browser_order_label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 6.dp))
            val (up, down) = when (sortNow) {
                SortBy.NAME -> stringResource(R.string.browser_a_to_z) to stringResource(R.string.browser_z_to_a)
                SortBy.DATE -> stringResource(R.string.browser_oldest_first) to stringResource(R.string.browser_newest_first)
                SortBy.SIZE -> stringResource(R.string.browser_smallest_first) to stringResource(R.string.browser_largest_first)
                SortBy.TYPE -> stringResource(R.string.browser_a_to_z) to stringResource(R.string.browser_z_to_a)
            }
            ChoiceChips(listOf(false to up, true to down), descendingNow, { d -> descendingNow = d; onSort(sortNow, d) }, Modifier.padding(horizontal = 20.dp))
            Text(stringResource(R.string.browser_layout_label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 6.dp))
            ChoiceChips(listOf(false to stringResource(R.string.browser_list_label), true to stringResource(R.string.browser_grid_label)), gridNow, { g -> gridNow = g; onGrid(g) }, Modifier.padding(horizontal = 20.dp))
            Column(Modifier.padding(top = 12.dp)) {
                SwitchRow(stringResource(R.string.browser_folders_first), checked = foldersFirstNow, onChange = { foldersFirstNow = it; onFoldersFirst(it) })
                SwitchRow(stringResource(R.string.browser_show_hidden), stringResource(R.string.browser_hidden_names_note), checked = showHiddenNow, onChange = { showHiddenNow = it; onHidden(it) })
            }
        }
    }
}

/** Everything about one item, with checksums worked out only when asked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(file: File, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val info by produceState<List<Pair<String, String>>?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val dir = file.isDirectory
            val files = if (dir) file.walkTopDown().count { it.isFile } else 0
            listOfNotNull(
                context.getString(R.string.common_name) to file.name,
                context.getString(R.string.browser_where_label) to (file.parent ?: "/"),
                context.getString(R.string.common_type) to if (dir) context.getString(R.string.browser_folder_label) else (android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: context.getString(kindOf(file).labelRes)),
                context.getString(R.string.common_size) to if (dir) humanSize(FileOps.size(file)) else context.getString(R.string.browser_size_with_bytes, humanSize(FileOps.size(file)), intText(locale, file.length())),
                if (dir) context.getString(R.string.browser_contains_label) to context.resources.getQuantityString(R.plurals.browser_files_count, files, files) else null,
                context.getString(R.string.browser_modified_label) to DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(file.lastModified())),
                context.getString(R.string.browser_hidden_label) to context.getString(if (file.name.startsWith(".")) R.string.common_yes else R.string.common_no),
                context.getString(R.string.browser_permissions_label) to listOf(if (file.canRead()) context.getString(R.string.browser_perm_read) else null, if (file.canWrite()) context.getString(R.string.browser_perm_write) else null).filterNotNull().joinToString(", ").ifEmpty { context.getString(R.string.browser_perm_none) },
            ) + LinuxInfo.of(file, context)
        }
    }
    val hashes = remember { mutableStateMapOf<String, String>() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(bottom = 24.dp),
        ) {
            Text(stringResource(R.string.common_details), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            info.orEmpty().forEach { (k, v) ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer { Text(v, style = MaterialTheme.typography.bodyLarge) }
                }
            }
            if (file.isFile) {
                listOf("MD5", "SHA-1", "SHA-256").forEach { algo ->
                    val h = hashes[algo]
                    if (h == null) {
                        SettingsRow(algo, stringResource(R.string.browser_tap_to_work_out), onClick = { hashes[algo] = "…" })
                    } else {
                        if (h == "…") LaunchedEffect(algo) { hashes[algo] = withContext(Dispatchers.IO) { runCatching { FileOps.hash(file, algo) }.getOrElse { context.getString(R.string.browser_couldnt_read_file) } } }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                            Text(algo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SelectionContainer { Text(if (h == "…") stringResource(R.string.browser_working) else h, style = CodeStyle) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * What Linux knows about a file beyond its name and size: the full permission bits, its owner
 * and group, where a symbolic link points, and its SELinux label. Shown as Material Files does.
 */
object LinuxInfo {
    fun of(file: File, context: android.content.Context): List<Pair<String, String>> = runCatching {
        val st = android.system.Os.lstat(file.path)
        val out = ArrayList<Pair<String, String>>()
        if (android.system.OsConstants.S_ISLNK(st.st_mode)) {
            out += context.getString(R.string.browser_links_to) to runCatching { android.system.Os.readlink(file.path) }.getOrDefault("?")
        }
        out += context.getString(R.string.browser_mode_label) to "${modeString(st.st_mode)} (${"%04o".format(java.util.Locale.US, st.st_mode and 0xFFF)})"
        out += context.getString(R.string.browser_owner_label) to context.getString(R.string.browser_owner_value, nameOf(st.st_uid), st.st_uid, nameOf(st.st_gid), st.st_gid)
        out += context.getString(R.string.browser_inode_label) to context.resources.getQuantityString(R.plurals.browser_inode_value, st.st_nlink.toInt(), st.st_ino, st.st_nlink.toInt())
        runCatching { String(android.system.Os.getxattr(file.path, "security.selinux")).trimEnd('\u0000') }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.let { out += "SELinux" to it }
        out
    }.getOrDefault(emptyList())

    /** "drwxr-x---" from the mode bits. */
    fun modeString(mode: Int): String {
        val type = when (mode and 0xF000) { 0x4000 -> 'd'; 0xA000 -> 'l'; 0x2000 -> 'c'; 0x6000 -> 'b'; 0x1000 -> 'p'; 0xC000 -> 's'; else -> '-' }
        val bits = "rwxrwxrwx"
        val sb = StringBuilder().append(type)
        for (i in 0 until 9) sb.append(if (mode and (1 shl (8 - i)) != 0) bits[i] else '-')
        // setuid, setgid and sticky show in the execute places, as ls does.
        fun mark(at: Int, flag: Int, on: Char, off: Char) { if (mode and flag != 0) sb.setCharAt(at, if (sb[at] == 'x') on else off) }
        mark(3, 0x800, 's', 'S'); mark(6, 0x400, 's', 'S'); mark(9, 0x200, 't', 'T')
        return sb.toString()
    }

    /** Android's names for app and system ids: u0_a123 for apps, else the well-known ones. */
    private fun nameOf(id: Int): String = when {
        id == 0 -> "root"
        id == 1000 -> "system"
        id == 1023 -> "media_rw"
        id == 1028 -> "sdcard_r"
        id == 1015 -> "sdcard_rw"
        id == 9997 -> "everybody"
        id % 100_000 >= 10_000 -> "u${id / 100_000}_a${id % 100_000 - 10_000}"
        else -> id.toString()
    }
}
