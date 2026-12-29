package com.prempoddar.oaf.ui.viewers

import com.prempoddar.oaf.ui.design.tap
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import com.prempoddar.oaf.ui.design.toggled
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.FindReplace
import com.prempoddar.oaf.export.PrintHtml
import com.prempoddar.oaf.export.Printing
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.TableRows
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.sheet.A1
import com.prempoddar.oaf.sheet.CellStyle
import com.prempoddar.oaf.sheet.Clip
import com.prempoddar.oaf.sheet.Csv
import com.prempoddar.oaf.sheet.CsvDialect
import com.prempoddar.oaf.sheet.Evaluator
import com.prempoddar.oaf.sheet.NumFmt
import com.prempoddar.oaf.sheet.Ods
import com.prempoddar.oaf.sheet.SheetEditor
import com.prempoddar.oaf.sheet.Value
import com.prempoddar.oaf.sheet.Xls
import com.prempoddar.oaf.sheet.Xlsx
import com.prempoddar.oaf.sheet.XlsxDoc
import com.prempoddar.oaf.text.TextLoad
import com.prempoddar.oaf.ui.CodeStyle
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.ViewerScaffold
import com.prempoddar.oaf.ui.rememberChrome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

private sealed interface SheetLoaded {
    /** [xlsx] is set for Excel files (saved in place); [csv] for delimited text; neither for read-only formats. */
    class Ready(val editor: SheetEditor, val xlsx: XlsxDoc?, val original: File?, val csv: CsvDialect?, var position: Int = 0) : SheetLoaded
    class Failed(val reason: String) : SheetLoaded
}

private fun loadSheet(context: Context, source: DocSource): SheetLoaded {
    val file = source.local(context)
    return when (source.kind) {
        FileKind.XLSX -> Xlsx.read(file).let { SheetLoaded.Ready(SheetEditor(it.workbook), it, file, null) }
        FileKind.XLS -> SheetLoaded.Ready(SheetEditor(Xls.read(file)), null, null, null)
        FileKind.ODS -> SheetLoaded.Ready(SheetEditor(Ods.read(file)), null, null, null)
        FileKind.TSV -> Csv.read(file, tsv = true).let { (wb, d) -> SheetLoaded.Ready(SheetEditor(wb), null, null, d) }
        else -> Csv.read(file).let { (wb, d) -> SheetLoaded.Ready(SheetEditor(wb), null, null, d) }
    }
}

private val FILL_COLOURS = listOf(0xFFFFF2CC, 0xFFE2EFDA, 0xFFDDEBF7, 0xFFFCE4D6, 0xFFEDEDED, 0xFFFFC000, 0xFF70AD47, 0xFF5B9BD5, 0xFFC00000, 0xFF7030A0).map { it.toInt() }
private val TEXT_COLOURS = listOf(0xFFC00000, 0xFFED7D31, 0xFFBF9000, 0xFF548235, 0xFF2F5D8C, 0xFF7030A0, 0xFF7F7F7F).map { it.toInt() }

// Labels are string resources; the currency label takes the currency symbol as its argument,
// and its format code is built from the same symbol at the display site.
private val NUMBER_FORMATS: List<Pair<Int, String?>> = listOf(
    R.string.viewer_numfmt_general to null, R.string.viewer_numfmt_number to "#,##0.00",
    R.string.viewer_numfmt_whole to "0", R.string.viewer_numfmt_percent to "0.0%",
    R.string.viewer_numfmt_currency to null, R.string.viewer_numfmt_date to "yyyy-mm-dd",
    R.string.viewer_numfmt_long_date to "d mmmm yyyy", R.string.viewer_numfmt_time to "h:mm",
    R.string.viewer_numfmt_text to "@",
)

@Composable
fun SheetScreen(source: DocSource, onBack: () -> Unit) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val loaded by produceState<SheetLoaded?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val position = runCatching { AppGraph.prefs.position(source.uri.toString()) }.getOrDefault(0)
                loadSheet(context, source).also { if (it is SheetLoaded.Ready) it.position = position }
            }.getOrElse { SheetLoaded.Failed(it.message ?: context.getString(R.string.viewer_couldnt_read_spreadsheet)) }
        }
    }
    when (val l = loaded) {
        is SheetLoaded.Ready -> SheetBody(source, l, onBack)
        else -> ViewerScaffold(title = source.name, subtitle = stringResource(source.kind.labelRes), chrome = rememberChrome(), autoHide = false, onBack = onBack) {
            if (l is SheetLoaded.Failed) ViewerError(source.name, l.reason, onOpenWith = { openElsewhere(context, source) }, onBack = onBack)
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun SheetBody(source: DocSource, l: SheetLoaded.Ready, onBack: () -> Unit) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val editor = l.editor
    var tick by remember { mutableIntStateOf(0) }
    fun act(block: SheetEditor.() -> Unit) { editor.block(); tick = editor.version }
    val grid = remember { GridState() }

    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    val fieldFocus = remember { FocusRequester() }
    var clip by remember { mutableStateOf<Clip?>(null) }
    var menu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var goTo by rememberSaveable { mutableStateOf(false) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    // Position is sheet, first visible row and column, 8/12/12 bits each.
    val restoredSheet = (l.position ushr 24) and 0xFF
    val restoredRow = (l.position ushr 12) and 0xFFF
    val restoredCol = l.position and 0xFFF
    val hasRestored = l.position != 0
    var readyToSave by remember { mutableStateOf(!hasRestored) }
    LaunchedEffect(l.position) {
        if (hasRestored) {
            if (restoredSheet in editor.wb.sheets.indices) act { active = restoredSheet; select(restoredRow, restoredCol) }
            repeat(3) { withFrameNanos { } }
            val g = grid.geo
            if (g != null) {
                val maxX = (g.cols.start(maxOf(editor.sheet.maxCol + 6, 26)) - (grid.viewW - g.headerW)).coerceAtLeast(0f)
                val maxY = (g.rows.start(maxOf(editor.sheet.maxRow + 30, 100)) - (grid.viewH - g.headerH)).coerceAtLeast(0f)
                grid.sx = (g.cols.start(restoredCol) - g.frozenW).coerceIn(0f, maxX)
                grid.sy = (g.rows.start(restoredRow) - g.frozenH).coerceIn(0f, maxY)
            }
        }
        readyToSave = true
    }
    LaunchedEffect(readyToSave, editor, grid) {
        if (!readyToSave) return@LaunchedEffect
        snapshotFlow {
            tick
            val sx = grid.sx
            val sy = grid.sy
            val g = grid.geo
            val sheet = editor.active.coerceIn(0, 0xFF)
            val col = g?.cols?.indexAt(sx + g.frozenW)?.coerceIn(0, 0xFFF) ?: 0
            val row = g?.rows?.indexAt(sy + g.frozenH)?.coerceIn(0, 0xFFF) ?: 0
            (sheet shl 24) or (row shl 12) or col
        }.distinctUntilChanged().collectLatest { pos ->
            // Saving rewrites all preferences; wait for the scrolling to settle.
            delay(600)
            runCatching { AppGraph.prefs.savePosition(source.uri.toString(), pos) }
        }
    }

    // The formula bar follows the cursor while not typing.
    LaunchedEffect(editor.cursor, editor.active, tick) {
        if (!editing) draft = TextFieldValue(editor.inputAt(editor.cursor.first, editor.cursor.second))
    }

    fun commit(move: Pair<Int, Int>? = 1 to 0) {
        val (r, c) = editor.cursor
        if (draft.text != editor.inputAt(r, c)) act { commit(draft.text) }
        editing = false
        focus.clearFocus()
        if (move != null) act { select(r + move.first, c + move.second) }
        grid.reveal(editor.cursor.first, editor.cursor.second)
    }

    fun cancel() {
        editing = false
        draft = TextFieldValue(editor.inputAt(editor.cursor.first, editor.cursor.second))
        focus.clearFocus()
    }

    fun startEditing() {
        editing = true
        draft = draft.copy(selection = TextRange(draft.text.length))
        scope.launch { fieldFocus.requestFocus() }
    }

    val readOnlyFormat = l.xlsx == null && l.csv == null
    // Encoded fully in memory before any destination is opened: opening the original for
    // writing truncates it, and the XLSX writer still has to read parts of it back.
    fun encode(asXlsx: Boolean): ByteArray {
        if (asXlsx || l.csv == null) {
            val doc = l.xlsx?.let { XlsxDoc(editor.wb, it.xfStyles) } ?: XlsxDoc(editor.wb, emptyList())
            return ByteArrayOutputStream().also { Xlsx.write(doc, if (asXlsx && l.xlsx == null) null else l.original, it) }.toByteArray()
        }
        return TextLoad.encode(Csv.write(editor.wb.sheets[0], l.csv.delimiter), l.csv.format)
    }

    val saveAsXlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            saving = true
            val ok = withContext(Dispatchers.IO) { runCatching { val bytes = encode(asXlsx = true); context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }.isSuccess }
            saving = false
            // A copy elsewhere doesn't write the original, so the sheet stays dirty.
            if (ok) tick++
            Toast.makeText(context, if (ok) R.string.viewer_saved_as_excel else R.string.viewer_couldnt_save, Toast.LENGTH_SHORT).show()
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Csv.write(editor.sheet, ',').toByteArray()) } }.isSuccess
            }
            Toast.makeText(context, if (ok) context.getString(R.string.viewer_exported_sheet, editor.sheet.name) else context.getString(R.string.viewer_couldnt_export), Toast.LENGTH_SHORT).show()
        }
    }
    val baseName = source.name.substringBeforeLast('.')

    fun save(then: () -> Unit = {}) {
        if (editing) commit(null)
        if (readOnlyFormat) { saveAsXlsx.launch("$baseName.xlsx"); return }
        scope.launch {
            saving = true
            val ok = withContext(Dispatchers.IO) {
                runCatching { if (!source.canWrite(context)) error("read-only"); val bytes = encode(asXlsx = false); source.openOutput(context).use { it.write(bytes) } }.isSuccess
            }
            saving = false
            if (ok) {
                editor.markSaved(); tick++
                Toast.makeText(context, R.string.viewer_saved, Toast.LENGTH_SHORT).show()
                then()
            } else saveAsXlsx.launch(if (l.csv != null) source.name else "$baseName.xlsx")
        }
    }

    fun copy(cut: Boolean) {
        if (editing) return
        val c = editor.copy(cut)
        clip = c
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("cells", c.text))
        Toast.makeText(context, if (cut) R.string.viewer_cut_hint else R.string.viewer_copied, Toast.LENGTH_SHORT).show()
    }

    fun paste() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        val c = clip
        if (c != null && (text == null || text == c.text)) {
            act { if (paste(c)) clip = null }
        } else if (text != null) {
            act { pasteText(text) }
        }
    }

    val dirty = editor.unsaved > 0 || (editing && draft.text != editor.inputAt(editor.cursor.first, editor.cursor.second))
    BackHandler(enabled = editing || finding || dirty) {
        when {
            editing -> cancel()
            finding -> finding = false
            else -> confirmLeave = true
        }
    }

    ViewerScaffold(
        title = (if (dirty) "• " else "") + source.name,
        subtitle = if (readOnlyFormat) stringResource(R.string.viewer_kind_saves_xlsx, stringResource(source.kind.labelRes)) else stringResource(source.kind.labelRes),
        chrome = rememberChrome(), autoHide = false,
        onBack = { if (dirty) confirmLeave = true else onBack() },
        actions = {
            IconButton(enabled = editor.canUndo && !editing, onClick = tap { act { undo() } }) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.common_undo)) }
            IconButton(enabled = editor.canRedo && !editing, onClick = tap { act { redo() } }) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.viewer_redo)) }
            IconButton(enabled = dirty && !saving, onClick = tap { save() }) {
                if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Save, stringResource(R.string.common_save))
            }
            Box {
                IconButton(onClick = tap { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_find_ellipsis)) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, onClick = tap { menu = false; finding = true })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_go_to_cell_ellipsis)) }, onClick = tap { menu = false; goTo = true })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_reset_zoom)) }, onClick = tap { menu = false; grid.zoom = 1f })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_save_as_excel_ellipsis)) }, onClick = tap { menu = false; saveAsXlsx.launch("$baseName.xlsx") })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_export_sheet_csv_ellipsis)) }, onClick = tap { menu = false; exportCsv.launch("$baseName - ${editor.sheet.name}.csv") })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_print_or_save_pdf)) }, onClick = tap { menu = false; Printing.printHtml(context, source.name, PrintHtml.sheet(source.name, editor.sheet)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = tap { menu = false; shareSource(context, source) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_open_with_ellipsis)) }, onClick = tap { menu = false; openElsewhere(context, source) })
                }
            }
        },
    ) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        Column(Modifier.fillMaxSize().imePadding().padding(top = insets.calculateTopPadding() + 64.dp)) {
            FormulaBar(
                address = editor.selection.let { s -> if (s.r1 == s.r2 && s.c1 == s.c2) A1.name(s.r1, s.c1) else A1.name(s.r1, s.c1) + ":" + A1.name(minOf(s.r2, 99_999), s.c2) },
                value = draft, editing = editing, focus = fieldFocus,
                onAddress = { goTo = true },
                onChange = { draft = it },
                onFocus = { if (it && !editing) startEditing() },
                onDone = { commit() }, onCancel = { cancel() },
            )
            if (editing && draft.text.startsWith("=")) FunctionHints(draft) { draft = it }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SheetGrid(
                    editor = editor, tick = tick, state = grid, paper = paper,
                    headerColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxSize(),
                    onTap = { hit ->
                        when (hit) {
                            Hit.Corner -> { if (editing) commit(null); act { selectAll() } }
                            is Hit.Col -> { if (editing) commit(null); act { selectCol(hit.c) } }
                            is Hit.Row -> { if (editing) commit(null); act { selectRow(hit.r) } }
                            is Hit.Cell -> when {
                                // While typing a formula, tapping a cell adds its address.
                                editing && draft.text.startsWith("=") -> {
                                    val ref = A1.name(hit.r, hit.c)
                                    val t = draft.text; val s = draft.selection
                                    draft = TextFieldValue(t.substring(0, s.min) + ref + t.substring(s.max), TextRange(s.min + ref.length))
                                }
                                editing -> { commit(null); act { select(hit.r, hit.c) } }
                                editor.cursor == (hit.r to hit.c) && editor.selection.let { it.r1 == it.r2 && it.c1 == it.c2 || editor.sheet.merges.any { m -> m == it } } -> startEditing()
                                else -> act { select(hit.r, hit.c) }
                            }
                        }
                    },
                    onRangeStart = { r, c -> if (editing) commit(null); act { select(r, c) } },
                    onRangeTo = { r, c -> act { select(r, c, extend = true) } },
                    onResize = { c, w -> act { setColumnWidth(c, w) } },
                )
                SelectionStats(editor, tick, Modifier.align(Alignment.BottomEnd).padding(8.dp))
            }
            if (finding) FindBar(editor, onGo = { r, c -> act { select(r, c) }; grid.reveal(r, c) }, onClose = { finding = false })
            else if (!editing) FormatBar(editor, tick, act = ::act, onCopy = ::copy, onPaste = ::paste, canPaste = true)
            SheetTabs(editor, tick, allowAdd = l.csv == null, act = ::act, onSwitch = { if (editing) commit(null); act { active = it }; grid.sx = 0f; grid.sy = 0f })
        }
    }

    if (goTo) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { goTo = false },
            title = { Text(stringResource(R.string.viewer_go_to_cell)) },
            text = { OutlinedTextField(text, { text = it }, placeholder = { Text(stringResource(R.string.viewer_cell_example)) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = tap {
                    val target = A1.parse(text.trim())
                    if (target != null) { act { select(target.first, target.second) }; grid.reveal(target.first, target.second); goTo = false }
                    else Toast.makeText(context, R.string.viewer_not_cell_address, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.viewer_go)) }
            },
            dismissButton = { TextButton(onClick = tap { goTo = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.viewer_save_changes_title)) },
            text = { Text(if (readOnlyFormat) stringResource(R.string.viewer_kind_files_saved_excel, stringResource(source.kind.labelRes)) else stringResource(R.string.viewer_edited_file, source.name)) },
            confirmButton = { TextButton(onClick = tap { confirmLeave = false; save(then = onBack) }) { Text(stringResource(R.string.common_save)) } },
            dismissButton = { TextButton(onClick = tap { confirmLeave = false; onBack() }) { Text(stringResource(R.string.viewer_discard)) } },
        )
    }
}

@Composable
private fun FormulaBar(
    address: String, value: TextFieldValue, editing: Boolean, focus: FocusRequester,
    onAddress: () -> Unit, onChange: (TextFieldValue) -> Unit, onFocus: (Boolean) -> Unit, onDone: () -> Unit, onCancel: () -> Unit,
) {
    val paper = LocalPaper.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                address, style = CodeStyle, color = paper.accent, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onAddress).widthIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            )
            Text("ƒx", color = paper.faint, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 6.dp))
            BasicTextField(
                value = value, onValueChange = onChange,
                textStyle = CodeStyle.copy(color = paper.ink), cursorBrush = SolidColor(paper.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                maxLines = 4,
                modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (editing) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .then(if (editing) Modifier.border(1.dp, paper.accent.copy(alpha = 0.5f), RoundedCornerShape(8.dp)) else Modifier)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
            if (editing) {
                IconButton(onClick = tap(onCancel), modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, stringResource(R.string.common_cancel)) }
                IconButton(onClick = tap(onDone), modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Check, stringResource(R.string.viewer_enter), tint = paper.accent) }
            }
        }
    }
}

/** Function names matching what's being typed, one tap to insert. */
@Composable
private fun FunctionHints(value: TextFieldValue, onPick: (TextFieldValue) -> Unit) {
    val paper = LocalPaper.current
    val before = value.text.substring(0, value.selection.min)
    val word = Regex("[A-Za-z][A-Za-z0-9.]*$").find(before)?.value
    val matches = remember(word) { if (word == null) emptyList() else Evaluator.FUNCTIONS.filter { it.startsWith(word, ignoreCase = true) }.take(12) }
    if (matches.isEmpty()) return
    LazyRow(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(matches) { name ->
            Text(
                name, style = MaterialTheme.typography.labelLarge, color = paper.accent,
                modifier = Modifier.clip(CircleShape).background(paper.accent.copy(alpha = 0.12f)).clickable {
                    val start = before.length - word!!.length
                    val rest = value.text.substring(value.selection.max)
                    val text = value.text.substring(0, start) + name + "(" + rest
                    onPick(TextFieldValue(text, TextRange(start + name.length + 1)))
                }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Sum, average and count of the selected numbers, like a spreadsheet's status bar. */
@Composable
private fun SelectionStats(editor: SheetEditor, tick: Int, modifier: Modifier) {
    val paper = LocalPaper.current
    val stats = remember(tick, editor.selection, editor.active) {
        val s = editor.selection
        if (s.r1 == s.r2 && s.c1 == s.c2) null else {
            val sheet = editor.sheet
            val values = sheet.cells.entries.filter { s.contains(sheet.row(it.key), sheet.col(it.key)) }.map { it.value.value }
            val nums = values.mapNotNull { (it as? Value.Num)?.v }
            val count = values.count { it != Value.Empty }
            if (count == 0) null
            else count to if (nums.isEmpty()) null else nums.sum() to nums.average()
        }
    } ?: return
    val sums = stats.second
    Text(
        if (sums != null) stringResource(R.string.viewer_selection_stats, Value.formatNumber(sums.first), Value.formatNumber(sums.second), stats.first)
        else stringResource(R.string.viewer_selection_count, stats.first), style = MaterialTheme.typography.labelMedium, color = paper.ink,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun FormatBar(editor: SheetEditor, tick: Int, act: (SheetEditor.() -> Unit) -> Unit, onCopy: (Boolean) -> Unit, onPaste: () -> Unit, canPaste: Boolean) {
    val paper = LocalPaper.current
    val style = remember(tick, editor.cursor, editor.active) { editor.cursorStyle }
    var open by remember { mutableStateOf<String?>(null) }
    @Composable
    fun Toggle(on: Boolean, icon: ImageVector, label: String, change: (CellStyle) -> CellStyle) {
        IconToggleButton(checked = on, onCheckedChange = toggled { act { style(change) } }) {
            Icon(icon, label, tint = if (on) paper.accent else paper.ink)
        }
    }
    @Composable
    fun Menu(key: String, icon: ImageVector, label: String, content: @Composable () -> Unit) {
        Box {
            IconButton(onClick = tap { open = key }) { Icon(icon, label) }
            DropdownMenu(open == key, onDismissRequest = { open = null }) { content() }
        }
    }
    fun item(text: String, run: SheetEditor.() -> Unit): @Composable () -> Unit = {
        DropdownMenuItem(text = { Text(text) }, onClick = tap { open = null; act(run) })
    }

    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Toggle(style.bold, Icons.Rounded.FormatBold, stringResource(R.string.viewer_bold)) { it.copy(bold = !style.bold) }
            Toggle(style.italic, Icons.Rounded.FormatItalic, stringResource(R.string.viewer_italic)) { it.copy(italic = !style.italic) }
            Toggle(style.underline, Icons.Rounded.FormatUnderlined, stringResource(R.string.viewer_underline)) { it.copy(underline = !style.underline) }
            Toggle(style.strike, Icons.Rounded.FormatStrikethrough, stringResource(R.string.viewer_strikethrough)) { it.copy(strike = !style.strike) }
            val alignIcon = when (style.align) { CellStyle.Align.CENTER -> Icons.Rounded.FormatAlignCenter; CellStyle.Align.RIGHT -> Icons.Rounded.FormatAlignRight; else -> Icons.Rounded.FormatAlignLeft }
            IconButton(onClick = tap {
                val next = when (style.align) { CellStyle.Align.GENERAL, CellStyle.Align.LEFT -> CellStyle.Align.CENTER; CellStyle.Align.CENTER -> CellStyle.Align.RIGHT; CellStyle.Align.RIGHT -> CellStyle.Align.GENERAL }
                act { style { it.copy(align = next) } }
            }) { Icon(alignIcon, stringResource(R.string.viewer_alignment), tint = if (style.align != CellStyle.Align.GENERAL) paper.accent else paper.ink) }
            Menu("fill", Icons.Rounded.FormatColorFill, stringResource(R.string.viewer_fill_colour)) {
                Swatches(FILL_COLOURS, style.fill) { c -> open = null; act { style { it.copy(fill = c) } } }
            }
            Menu("text", Icons.Rounded.FormatColorText, stringResource(R.string.viewer_text_colour)) {
                Swatches(TEXT_COLOURS, style.color) { c -> open = null; act { style { it.copy(color = c) } } }
            }
            Box {
                TextButton(onClick = tap { open = "fmt" }) { Text("123", style = MaterialTheme.typography.labelLarge, color = if (style.numFmt != null) paper.accent else paper.ink) }
                DropdownMenu(open == "fmt", onDismissRequest = { open = null }) {
                    val currencySymbol = remember { runCatching { java.util.Currency.getInstance(java.util.Locale.getDefault()).symbol }.getOrDefault("$") }
                    NUMBER_FORMATS.forEach { (labelRes, code) ->
                        val fmtCode = if (labelRes == R.string.viewer_numfmt_currency) "$currencySymbol#,##0.00" else code
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (labelRes == R.string.viewer_numfmt_currency) stringResource(labelRes, currencySymbol) else stringResource(labelRes),
                                    fontWeight = if (style.numFmt == fmtCode) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = tap { open = null; act { style { it.copy(numFmt = fmtCode) } } },
                        )
                    }
                }
            }
            IconButton(onClick = tap { act { style { CellStyle.DEFAULT } } }) { Icon(Icons.Rounded.FormatClear, stringResource(R.string.viewer_clear_formatting)) }
            VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
            IconButton(onClick = tap { onCopy(false) }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy)) }
            IconButton(onClick = tap { onCopy(true) }) { Icon(Icons.Rounded.ContentCut, stringResource(R.string.viewer_cut)) }
            IconButton(enabled = canPaste, onClick = tap(onPaste)) { Icon(Icons.Rounded.ContentPaste, stringResource(R.string.viewer_paste)) }
            VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
            Menu("rows", Icons.Rounded.TableRows, stringResource(R.string.viewer_rows_and_columns)) {
                item(stringResource(R.string.viewer_insert_row_above)) { insertRows(below = false) }()
                item(stringResource(R.string.viewer_insert_row_below)) { insertRows(below = true) }()
                item(stringResource(R.string.viewer_delete_row)) { deleteRows() }()
                HorizontalDivider()
                item(stringResource(R.string.viewer_insert_column_left)) { insertCols(right = false) }()
                item(stringResource(R.string.viewer_insert_column_right)) { insertCols(right = true) }()
                item(stringResource(R.string.viewer_delete_column)) { deleteCols() }()
                HorizontalDivider()
                item(stringResource(R.string.viewer_fill_down)) { fill(down = true) }()
                item(stringResource(R.string.viewer_fill_right)) { fill(down = false) }()
                item(stringResource(R.string.viewer_clear_contents)) { clear() }()
                item(if (editor.sheet.merges.any { m -> m.r1 <= editor.selection.r2 && m.r2 >= editor.selection.r1 && m.c1 <= editor.selection.c2 && m.c2 >= editor.selection.c1 }) stringResource(R.string.viewer_unmerge_cells) else stringResource(R.string.viewer_merge_cells)) { toggleMerge() }()
                item(if (editor.sheet.frozenRows + editor.sheet.frozenCols > 0) stringResource(R.string.viewer_unfreeze_panes) else stringResource(R.string.viewer_freeze_panes)) { toggleFreeze() }()
            }
            Menu("sort", Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.common_sort)) {
                item(stringResource(R.string.viewer_sort_ascending)) { sort(ascending = true) }()
                item(stringResource(R.string.viewer_sort_descending)) { sort(ascending = false) }()
            }
            TextButton(onClick = tap { act { autoSum() } }) { Text("Σ", style = MaterialTheme.typography.titleMedium, color = paper.ink) }
            IconButton(onClick = tap { open = "replace" }) { Icon(Icons.Rounded.FindReplace, stringResource(R.string.common_replace)) }
        }
    }
    if (open == "replace") ReplaceDialog(onDismiss = { open = null }) { find, with, matchCase ->
        var n = 0
        act { n = replaceAll(find, with, matchCase) }
        n
    }
}

@Composable
private fun ReplaceDialog(onDismiss: () -> Unit, onReplace: (String, String, Boolean) -> Int) {
    val context = LocalContext.current
    var find by remember { mutableStateOf("") }
    var with by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.viewer_replace_in_sheet)) },
        text = {
            Column {
                OutlinedTextField(find, { find = it }, label = { Text(stringResource(R.string.viewer_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(with, { with = it }, label = { Text(stringResource(R.string.viewer_replace_with)) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { matchCase = !matchCase }.padding(top = 8.dp)) {
                    Checkbox(matchCase, { matchCase = it })
                    Text(stringResource(R.string.viewer_match_case))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = find.isNotEmpty(), onClick = tap {
                val n = onReplace(find, with, matchCase)
                Toast.makeText(context, if (n == 0) context.getString(R.string.viewer_nothing_found) else context.resources.getQuantityString(R.plurals.viewer_replaced_in_cells, n, n), Toast.LENGTH_SHORT).show()
                onDismiss()
            }) { Text(stringResource(R.string.viewer_replace_all)) }
        },
        dismissButton = { TextButton(onClick = tap(onDismiss)) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun Swatches(colours: List<Int>, selected: Int?, onPick: (Int?) -> Unit) {
    val paper = LocalPaper.current
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        colours.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                row.forEach { c ->
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                            .then(if (selected == c) Modifier.border(2.dp, paper.accent, CircleShape) else Modifier.border(1.dp, paper.rule, CircleShape))
                            .clickable { onPick(c) },
                    )
                }
            }
        }
        TextButton(onClick = tap { onPick(null) }) { Text(stringResource(R.string.common_none)) }
    }
}

@Composable
private fun FindBar(editor: SheetEditor, onGo: (Int, Int) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var index by remember { mutableIntStateOf(-1) }
    val hits = remember(query, editor.active, editor.version) {
        if (query.isBlank()) emptyList() else {
            val s = editor.sheet
            s.cells.entries.filter { (_, cell) -> NumFmt.format(cell.value, cell.style.numFmt).contains(query, ignoreCase = true) || cell.input.contains(query, ignoreCase = true) }
                .map { s.row(it.key) to s.col(it.key) }.sortedWith(compareBy({ it.first }, { it.second }))
        }
    }
    fun go(step: Int) {
        if (hits.isEmpty()) return
        index = ((index + step) % hits.size + hits.size) % hits.size
        onGo(hits[index].first, hits[index].second)
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                query, { query = it; index = -1 }, singleLine = true, placeholder = { Text(stringResource(R.string.viewer_find_in_sheet)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(1) }),
                modifier = Modifier.weight(1f),
            )
            Text(if (hits.isEmpty()) "0" else stringResource(R.string.viewer_match_counter, index + 1, hits.size), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp))
            IconButton(onClick = tap { go(-1) }) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.common_previous)) }
            IconButton(onClick = tap { go(1) }) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.common_next)) }
            IconButton(onClick = tap(onClose)) { Icon(Icons.Rounded.Close, stringResource(R.string.common_close)) }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SheetTabs(editor: SheetEditor, tick: Int, allowAdd: Boolean, act: (SheetEditor.() -> Unit) -> Unit, onSwitch: (Int) -> Unit) {
    val paper = LocalPaper.current
    val context = LocalContext.current
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    val names = remember(tick, editor.wb.sheets.size) { editor.wb.sheets.map { it.name } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                itemsIndexed(names) { i, name ->
                    val on = i == editor.active
                    Box {
                        Text(
                            name, style = MaterialTheme.typography.labelLarge, color = if (on) paper.accent else paper.muted, maxLines = 1,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (on) paper.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .combinedClickable(onClick = { if (!on) onSwitch(i) }, onLongClick = { menuFor = i })
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                        DropdownMenu(menuFor == i, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.common_rename)) }, onClick = tap { menuFor = null; renaming = i })
                            if (i > 0) DropdownMenuItem(text = { Text(stringResource(if (rtl) R.string.viewer_move_right else R.string.viewer_move_left)) }, onClick = tap { menuFor = null; act { moveSheet(i, i - 1) } })
                            if (i < names.lastIndex) DropdownMenuItem(text = { Text(stringResource(if (rtl) R.string.viewer_move_left else R.string.viewer_move_right)) }, onClick = tap { menuFor = null; act { moveSheet(i, i + 1) } })
                            if (names.size > 1) DropdownMenuItem(text = { Text(stringResource(R.string.common_delete)) }, onClick = tap { menuFor = null; act { deleteSheet(i) } })
                        }
                    }
                }
            }
            if (allowAdd) IconButton(onClick = tap { act { addSheet() } }) { Icon(Icons.Rounded.Add, stringResource(R.string.viewer_add_sheet)) }
            Spacer(Modifier.width(4.dp))
        }
    }
    renaming?.let { i ->
        var text by remember(i) { mutableStateOf(names.getOrElse(i) { "" }) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.viewer_rename_sheet)) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = tap {
                    var ok = false
                    act { ok = renameSheet(i, text) }
                    if (ok) renaming = null else Toast.makeText(context, R.string.viewer_invalid_sheet_name, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.common_rename)) }
            },
            dismissButton = { TextButton(onClick = tap { renaming = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}
