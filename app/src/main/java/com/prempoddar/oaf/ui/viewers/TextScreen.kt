package com.prempoddar.oaf.ui.viewers

import com.prempoddar.oaf.ui.design.tap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import com.prempoddar.oaf.export.PrintHtml
import com.prempoddar.oaf.export.Printing
import android.annotation.SuppressLint
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.mutableStateSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.io.readNBytesCompat
import com.prempoddar.oaf.text.Highlighter
import com.prempoddar.oaf.text.LineIndex
import com.prempoddar.oaf.text.Pretty
import com.prempoddar.oaf.text.TextFormat
import com.prempoddar.oaf.text.TextLoad
import com.prempoddar.oaf.text.Token
import com.prempoddar.oaf.ui.CodeStyle
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.Paper
import com.prempoddar.oaf.ui.ReadingBody
import com.prempoddar.oaf.ui.ViewerScaffold
import com.prempoddar.oaf.ui.rememberChrome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer

private const val EDIT_LIMIT = 2L * 1024 * 1024
private const val HIGHLIGHT_EDIT_LIMIT = 300_000

private sealed interface TextLoaded {
    data class Small(val text: String, val format: TextFormat, val position: Int = 0) : TextLoaded
    data class Big(val index: LineIndex, val position: Int = 0) : TextLoaded
    data class Failed(val reason: String) : TextLoaded
}

private fun tokenColor(t: Token, p: Paper): SpanStyle = when (t) {
    Token.KEYWORD -> SpanStyle(color = if (p.dark) Color(0xFFC792EA) else Color(0xFF8E3FA8))
    Token.TYPE -> SpanStyle(color = if (p.dark) Color(0xFF82AAFF) else Color(0xFF2F5D8C))
    Token.STRING -> SpanStyle(color = if (p.dark) Color(0xFFC3E88D) else Color(0xFF3E7B2C))
    Token.COMMENT -> SpanStyle(color = p.faint, fontStyle = FontStyle.Italic)
    Token.NUMBER, Token.LITERAL -> SpanStyle(color = if (p.dark) Color(0xFFF78C6C) else Color(0xFFB4532A))
    Token.ANNOTATION -> SpanStyle(color = if (p.dark) Color(0xFFFFCB6B) else Color(0xFF9A6B00))
    Token.TAG -> SpanStyle(color = if (p.dark) Color(0xFFF07178) else Color(0xFFA63A3A))
    Token.ATTR, Token.KEY -> SpanStyle(color = if (p.dark) Color(0xFFFFCB6B) else Color(0xFF8A5A00))
}

/** Colours a whole text (used for files small enough to edit). */
private fun highlightAll(text: String, h: Highlighter?, p: Paper): AnnotatedString {
    if (h == null) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var mode = Highlighter.Mode.NORMAL
        var offset = 0
        text.split('\n').forEach { line ->
            val (spans, next) = h.line(line, mode)
            spans.forEach { addStyle(tokenColor(it.token, p), offset + it.start, offset + it.end) }
            mode = next
            offset += line.length + 1
        }
    }
}

@Composable
fun TextScreen(source: DocSource, onBack: () -> Unit) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    val chrome = rememberChrome()
    val speaker = rememberTextSpeaker()
    val highlighter = remember(source.kind, source.lang) { Highlighter.forKind(source.kind, source.lang) }
    val isCode = highlighter != null || source.kind == FileKind.CODE
    val loaded by produceState<TextLoaded?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = source.local(context)
                val position = runCatching { AppGraph.prefs.position(source.uri.toString()) }.getOrDefault(0)
                val format = TextLoad.format(file.inputStream().use { it.readNBytesCompat(8192) })
                if (file.length() <= EDIT_LIMIT) TextLoaded.Small(TextLoad.read(file, format), format, position)
                else TextLoaded.Big(LineIndex(file, format), position)
            }.getOrElse { TextLoaded.Failed(it.message ?: context.getString(R.string.viewer_couldnt_read_file)) }
        }
    }

    var editing by rememberSaveable(source.uri.toString()) { mutableStateOf(false) }
    var rendered by rememberSaveable(source.uri.toString()) { mutableStateOf(source.kind == FileKind.MARKDOWN || source.kind == FileKind.HTML) }
    var pretty by rememberSaveable(source.uri.toString()) { mutableStateOf(source.kind == FileKind.JSON || source.kind == FileKind.XML) }
    var wrap by rememberSaveable(source.uri.toString()) { mutableStateOf(!isCode) }
    var value by rememberSaveable(source.uri.toString(), stateSaver = mutableStateSaver(TextFieldValue.Saver)) { mutableStateOf(TextFieldValue("")) }
    var saved by rememberSaveable(source.uri.toString()) { mutableStateOf("") }
    var initialized by rememberSaveable(source.uri.toString()) { mutableStateOf(false) }
    val undo = remember { mutableStateListOf<TextFieldValue>() }
    val redo = remember { mutableStateListOf<TextFieldValue>() }
    var findOpen by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var fontScale by rememberSaveable(source.uri.toString()) { mutableStateOf(1f) }

    LaunchedEffect(loaded) {
        (loaded as? TextLoaded.Small)?.let {
            if (!initialized) { value = TextFieldValue(it.text); saved = it.text; initialized = true }
        }
    }
    // Unsaved changes stay unsaved when switching back to View, so View shows them too.
    val dirty = loaded is TextLoaded.Small && value.text != saved

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(source.mime ?: "text/plain")) { uri ->
        val l = loaded as? TextLoaded.Small ?: return@rememberLauncherForActivityResult
        uri ?: return@rememberLauncherForActivityResult
        val snapshot = value.text
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(TextLoad.encode(snapshot, l.format)) } }.isSuccess
            }
            if (ok) { saved = snapshot; Toast.makeText(context, R.string.viewer_saved_a_copy, Toast.LENGTH_SHORT).show() }
        }
    }
    fun save(onSaved: (() -> Unit)? = null) {
        val l = loaded as? TextLoaded.Small ?: return
        val snapshot = value.text
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { if (!source.canWrite(context)) error("read-only"); source.openOutput(context).use { it.write(TextLoad.encode(snapshot, l.format)) } }.isSuccess
            }
            if (ok) { saved = snapshot; Toast.makeText(context, R.string.viewer_saved, Toast.LENGTH_SHORT).show(); onSaved?.invoke() }
            else if (onSaved == null) saveCopy.launch(source.name)
            else Toast.makeText(context, R.string.viewer_couldnt_save, Toast.LENGTH_LONG).show()
        }
    }
    fun readAloud() {
        if (speaker.speaking) { speaker.stop(); return }
        when (val l = loaded) {
            is TextLoaded.Small -> speaker.speak(if (source.kind == FileKind.HTML && rendered) htmlToText(value.text) else value.text)
            is TextLoaded.Big -> scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        buildString {
                            for (i in 0 until l.index.count) {
                                if (i > 0) append('\n')
                                append(l.index.line(i))
                            }
                        }
                    }.getOrNull()
                }
                if (!text.isNullOrBlank()) speaker.speak(text)
            }
            else -> Unit
        }
    }

    BackHandler(enabled = dirty || findOpen) { if (findOpen) findOpen = false else confirmLeave = true }

    ViewerScaffold(
        title = (if (dirty) "• " else "") + source.name,
        subtitle = when (val l = loaded) {
            is TextLoaded.Small -> {
                val lines = l.text.count { it == '\n' } + 1
                if (l.format.crlf) stringResource(R.string.viewer_text_subtitle_crlf, stringResource(source.kind.labelRes), l.format.charset.displayName(), pluralStringResource(R.plurals.viewer_lines_count, lines, lines))
                else stringResource(R.string.viewer_text_subtitle, stringResource(source.kind.labelRes), l.format.charset.displayName(), pluralStringResource(R.plurals.viewer_lines_count, lines, lines))
            }
            is TextLoaded.Big -> stringResource(R.string.viewer_text_subtitle_big, stringResource(source.kind.labelRes), pluralStringResource(R.plurals.viewer_lines_count, l.index.count, l.index.count))
            else -> stringResource(source.kind.labelRes)
        },
        chrome = chrome, autoHide = !editing, onBack = { if (dirty) confirmLeave = true else onBack() },
        actions = {
            val twoModes = loaded is TextLoaded.Small && (source.kind == FileKind.MARKDOWN || source.kind == FileKind.HTML)
            if (editing) {
                IconButton(enabled = undo.isNotEmpty(), onClick = tap { redo += value; value = undo.removeAt(undo.lastIndex) }) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.common_undo)) }
                IconButton(enabled = redo.isNotEmpty(), onClick = tap { undo += value; value = redo.removeAt(redo.lastIndex) }) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.viewer_redo)) }
                IconButton(onClick = tap { findOpen = !findOpen }) { Icon(Icons.Rounded.Search, stringResource(R.string.viewer_find_and_replace)) }
                IconButton(enabled = dirty, onClick = tap(::save)) { Icon(Icons.Rounded.Save, stringResource(R.string.common_save)) }
            } else if (loaded is TextLoaded.Small && !twoModes) {
                IconButton(onClick = tap { editing = true; rendered = false; pretty = false; chrome.show() }) { Icon(Icons.Rounded.Edit, stringResource(R.string.common_edit)) }
            }
            // Placed after the edit-only icons: those grow leftwards, so View | Edit stays put.
            if (twoModes) ModeSwitch(editing, onView = { editing = false; rendered = true; findOpen = false }, onEdit = { editing = true; rendered = false; chrome.show() })
            Box {
                IconButton(onClick = tap { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (!editing && (source.kind == FileKind.MARKDOWN || source.kind == FileKind.HTML)) {
                        DropdownMenuItem(text = { Text(if (rendered) stringResource(R.string.viewer_show_source) else stringResource(R.string.viewer_show_formatted)) }, onClick = tap { menu = false; rendered = !rendered })
                    }
                    if (!editing && (source.kind == FileKind.JSON || source.kind == FileKind.XML)) {
                        DropdownMenuItem(text = { Text(if (pretty) stringResource(R.string.viewer_show_as_saved) else stringResource(R.string.viewer_format_nicely)) }, onClick = tap { menu = false; pretty = !pretty })
                    }
                    DropdownMenuItem(text = { Text(if (wrap) stringResource(R.string.viewer_dont_wrap_lines) else stringResource(R.string.viewer_wrap_lines)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.WrapText, null) }, onClick = tap { menu = false; wrap = !wrap })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_larger_text)) }, onClick = tap { menu = false; fontScale = (fontScale + 0.15f).coerceAtMost(2.5f) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_smaller_text)) }, onClick = tap { menu = false; fontScale = (fontScale - 0.15f).coerceAtLeast(0.6f) })
                    if (editing) DropdownMenuItem(text = { Text(stringResource(R.string.viewer_save_a_copy_ellipsis)) }, onClick = tap { menu = false; saveCopy.launch(source.name) })
                    if (loaded is TextLoaded.Small || loaded is TextLoaded.Big) {
                        DropdownMenuItem(
                            text = { Text(if (speaker.speaking) stringResource(R.string.viewer_stop_reading) else stringResource(R.string.viewer_read_aloud)) },
                            leadingIcon = { Icon(if (speaker.speaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp, null) },
                            onClick = tap { menu = false; readAloud() },
                        )
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_print_or_save_pdf)) }, onClick = tap { menu = false; (loaded as? TextLoaded.Small)?.let { l -> Printing.printHtml(context, source.name, PrintHtml.text(source.name, if (editing) value.text else l.text, markdown = source.kind == FileKind.MARKDOWN)) } })
                    DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = tap { menu = false; shareSource(context, source) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.viewer_open_with_ellipsis)) }, onClick = tap { menu = false; openElsewhere(context, source) })
                }
            }
        },
    ) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val style = (if (isCode) CodeStyle else ReadingBody).let { it.copy(fontSize = it.fontSize * fontScale, lineHeight = it.lineHeight * fontScale) }
        when (val l = loaded) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is TextLoaded.Failed -> Text(l.reason, color = paper.muted, modifier = Modifier.padding(24.dp).padding(top = 80.dp))
            is TextLoaded.Big -> LinesView(count = l.index.count, line = { l.index.line(it) }, style = style, numbers = isCode, wrap = wrap, insets = insets, onTap = chrome::toggle, highlighter = null, paper = paper, initial = l.position, uri = source.uri.toString())
            is TextLoaded.Small -> when {
                editing -> Column(Modifier.fillMaxSize().imePadding().padding(top = insets.calculateTopPadding() + 64.dp)) {
                    if (findOpen) FindBar(value, onChange = { v -> undo += value; value = v }, onClose = { findOpen = false })
                    Editor(value, onChange = { v ->
                        if (v.text != value.text) {
                            // One undo step per pause or per word.
                            if (undo.isEmpty() || v.text.lastOrNull()?.isWhitespace() == true || v.text.length - (undo.lastOrNull()?.text?.length ?: 0) > 30) undo += value
                            if (undo.size > 300) undo.removeAt(0)
                            redo.clear()
                        }
                        value = v
                    }, highlighter = highlighter.takeIf { value.text.length < HIGHLIGHT_EDIT_LIMIT }, style = style, wrap = wrap, paper = paper)
                }
                rendered && source.kind == FileKind.MARKDOWN -> HtmlView(
                    markdownToHtml(value.text.ifEmpty { l.text }, paper, fontScale), insets.calculateTopPadding(), chrome::toggle,
                    base = source.file?.parentFile?.let { android.net.Uri.fromFile(it).toString() + "/" },
                )
                rendered && source.kind == FileKind.HTML -> HtmlView(
                    value.text.ifEmpty { l.text }, insets.calculateTopPadding(), chrome::toggle, page = true,
                    base = source.file?.parentFile?.let { android.net.Uri.fromFile(it).toString() + "/" },
                )
                else -> {
                    val shown = remember(l.text, pretty) {
                        val p = if (pretty) (if (source.kind == FileKind.JSON) Pretty.json(l.text) else Pretty.xml(l.text)) else null
                        (p ?: l.text).split('\n')
                    }
                    val modes = remember(shown, highlighter) { lineModes(shown, highlighter) }
                    LinesView(shown.size, { shown[it] }, style, isCode, wrap, insets, chrome::toggle, highlighter, paper, modes, initial = l.position, uri = source.uri.toString())
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.viewer_save_changes_title)) },
            text = { Text(stringResource(R.string.viewer_edited_file, source.name)) },
            confirmButton = { TextButton(onClick = tap { confirmLeave = false; save { onBack() } }) { Text(stringResource(R.string.common_save)) } },
            dismissButton = { TextButton(onClick = tap { confirmLeave = false; onBack() }) { Text(stringResource(R.string.viewer_discard)) } },
        )
    }
}

/** The highlighter state at the start of each line, so lines can be coloured independently while scrolling. */
private fun lineModes(lines: List<String>, h: Highlighter?): Array<Highlighter.Mode>? {
    if (h == null || lines.size > 200_000) return null
    var m = Highlighter.Mode.NORMAL
    return Array(lines.size) { i -> m.also { m = h.line(lines[i], m).second } }
}

@Composable
private fun LinesView(
    count: Int, line: (Int) -> String, style: androidx.compose.ui.text.TextStyle, numbers: Boolean, wrap: Boolean,
    insets: PaddingValues, onTap: () -> Unit, highlighter: Highlighter?, paper: Paper, modes: Array<Highlighter.Mode>? = null,
    initial: Int = 0, uri: String? = null,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initial.coerceIn(0, (count - 1).coerceAtLeast(0)))
    if (uri != null) {
        LaunchedEffect(state, uri) {
            snapshotFlow { state.firstVisibleItemIndex }
                .distinctUntilChanged()
                .collect { i -> runCatching { AppGraph.prefs.savePosition(uri, i) } }
        }
    }
    val gutter = remember(count) { count.toString().length }
    val hScroll = rememberScrollState()
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }) {
        LazyColumn(
            Modifier.fillMaxSize().then(if (wrap) Modifier else Modifier.horizontalScroll(hScroll)),
            state = state,
            contentPadding = PaddingValues(top = insets.calculateTopPadding() + 72.dp, bottom = insets.calculateBottomPadding() + 40.dp, start = if (numbers) 8.dp else 22.dp, end = 22.dp),
        ) {
            items(count) { i ->
                val text = line(i)
                val annotated = if (highlighter != null && modes != null) {
                    val spans = highlighter.line(text, modes[i]).first
                    buildAnnotatedString { append(text); spans.forEach { addStyle(tokenColor(it.token, paper), it.start, it.end) } }
                } else AnnotatedString(text)
                Row {
                    if (numbers) Text((i + 1).toString().padStart(gutter), style = style.copy(color = paper.faint), modifier = Modifier.padding(end = 12.dp))
                    Text(annotated, style = style.copy(color = paper.ink), softWrap = wrap, modifier = if (wrap) Modifier.fillMaxWidth() else Modifier)
                }
            }
        }
    }
}

@Composable
private fun Editor(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, highlighter: Highlighter?, style: androidx.compose.ui.text.TextStyle, wrap: Boolean, paper: Paper) {
    val transform = remember(highlighter, paper) {
        VisualTransformation { text -> TransformedText(highlightAll(text.text, highlighter, paper), OffsetMapping.Identity) }
    }
    val v = rememberScrollState()
    val h = rememberScrollState()
    Box(Modifier.fillMaxSize().verticalScroll(v).then(if (wrap) Modifier else Modifier.horizontalScroll(h))) {
        BasicTextField(
            value = value, onValueChange = onChange,
            textStyle = style.copy(color = paper.ink),
            visualTransformation = transform,
            cursorBrush = SolidColor(paper.accent),
            modifier = (if (wrap) Modifier.fillMaxWidth() else Modifier.width(4000.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun FindBar(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, onClose: () -> Unit) {
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    val hits = remember(value.text, find, matchCase) {
        if (find.isEmpty()) emptyList() else Regex(Regex.escape(find), if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)).findAll(value.text).map { it.range }.toList()
    }
    var current by remember { mutableIntStateOf(0) }
    fun select(i: Int) {
        if (hits.isEmpty()) return
        current = (i + hits.size) % hits.size
        val r = hits[current]
        onChange(value.copy(selection = TextRange(r.first, r.last + 1)))
    }
    val paper = LocalPaper.current
    Surface(color = paper.chrome) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(find, { find = it; current = 0 }, placeholder = { Text(stringResource(R.string.viewer_find)) }, singleLine = true, modifier = Modifier.weight(1f),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                Text(if (hits.isEmpty()) "0" else stringResource(R.string.viewer_match_counter, current + 1, hits.size), style = MaterialTheme.typography.labelMedium, color = paper.muted, modifier = Modifier.padding(horizontal = 6.dp))
                IconButton(onClick = tap { select(current - 1) }) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.common_previous)) }
                IconButton(onClick = tap { select(current + 1) }) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.common_next)) }
                IconButton(onClick = tap(onClose)) { Icon(Icons.Rounded.Close, stringResource(R.string.common_close)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(replace, { replace = it }, placeholder = { Text(stringResource(R.string.viewer_replace_with)) }, singleLine = true, modifier = Modifier.weight(1f),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                TextButton(onClick = tap { matchCase = !matchCase }) { Text(if (matchCase) "Aa ✓" else "Aa", fontSize = 13.sp) }
                TextButton(enabled = hits.isNotEmpty(), onClick = tap {
                    val r = hits[current.coerceIn(hits.indices)]
                    val t = value.text.replaceRange(r, replace)
                    onChange(TextFieldValue(t, TextRange(r.first + replace.length)))
                }) { Text(stringResource(R.string.common_replace)) }
                TextButton(enabled = hits.isNotEmpty(), onClick = tap {
                    val t = value.text.replace(find, replace, ignoreCase = !matchCase)
                    onChange(TextFieldValue(t, TextRange(0)))
                }) { Text(stringResource(R.string.common_all)) }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlView(html: String, top: androidx.compose.ui.unit.Dp, onTap: () -> Unit, page: Boolean = false, base: String? = null) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).also { com.prempoddar.oaf.data.AppLocale.reapply(ctx) }.apply {
                // A web page runs as it would in a browser, with its scripts, saved state and the
                // pictures and styles beside it. Markdown we render ourselves needs none of that.
                settings.javaScriptEnabled = page
                settings.domStorageEnabled = page
                settings.allowFileAccess = true
                // Scripts in a local page must not read sibling files (fetch/XHR) or reach
                // other origins; plain <img>/<link> subresources beside it still load.
                @Suppress("DEPRECATION") settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION") settings.allowUniversalAccessFromFileURLs = false
                settings.allowContentAccess = false
                // OAF has no internet permission: pages show what's on the phone, nothing from the web.
                settings.blockNetworkLoads = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = page
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                if (!page) setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = object : android.webkit.WebViewClient() {
                    // Links to other sites open in the browser; links within the page stay here.
                    override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                        val url = request.url
                        // Only a real tap may leave for the browser; a script redirect stays put.
                        if (url.scheme == "http" || url.scheme == "https") {
                            if (request.hasGesture()) {
                                runCatching { view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url)) }
                            }
                            return true
                        }
                        if (url.scheme == "file") {
                            // Stay on the opened page: same-document fragments only, no
                            // navigating to sibling (or any other) files.
                            val current = view.url?.substringBefore('#')
                            return url.toString().substringBefore('#') != current
                        }
                        return true
                    }
                    override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                        // Subresources may come from beside the opened file (or OAF's own
                        // fonts for Markdown), nowhere else on disk.
                        val url = request.url
                        if (url.scheme == "file") {
                            val path = android.net.Uri.decode(url.path.orEmpty())
                            val basePath = base?.let { android.net.Uri.decode(android.net.Uri.parse(it).path.orEmpty()) }
                            val allowed = path.startsWith("/android_res/") || (basePath != null && path.startsWith(basePath))
                            if (!allowed) return android.webkit.WebResourceResponse("text/plain", "utf-8", null)
                        }
                        return null
                    }
                }
                setOnClickListener { onTap() }
            }
        },
        // Loaded once per text, so taps that show or hide the bars don't reload the page.
        update = { w ->
            if (w.tag != html) {
                w.tag = html
                w.loadDataWithBaseURL(base ?: "file:///android_res/", html, "text/html", "utf-8", null)
            }
        },
        // A web page uses the whole screen below the status bar, the title bar sliding over it as
        // a browser's does; Markdown keeps clear of the bar.
        modifier = Modifier.fillMaxSize().padding(top = if (page) top else top + 56.dp),
    )
}

/** Markdown rendered in the reader style, with fonts and colours matching the app theme. */
fun markdownToHtml(md: String, p: Paper, scale: Float = 1f): String {
    val ext = listOf(TablesExtension.create())
    val body = HtmlRenderer.builder().extensions(ext).escapeHtml(true).build().render(Parser.builder().extensions(ext).build().parse(md))
    return readerHtml(body, p, scale)
}

fun readerHtml(body: String, p: Paper, scale: Float = 1f): String {
    fun hex(c: Color) = "#%06X".format(java.util.Locale.US, 0xFFFFFF and android.graphics.Color.argb((c.alpha * 255).toInt(), (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()))
    return """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><style>
        @font-face { font-family: Literata; src: url('font/literata.ttf'); }
        @font-face { font-family: Mono; src: url('font/jetbrains_mono.ttf'); }
        body { font-family: Literata, serif; font-size: ${17 * scale}px; line-height: 1.6; color: ${hex(p.ink)}; background: transparent; margin: 0 22px 60px; overflow-wrap: anywhere; }
        h1, h2, h3, h4, h5, h6 { line-height: 1.25; margin: 1.4em 0 .5em; } h1 { font-size: 1.7em } h2 { font-size: 1.35em } h3 { font-size: 1.15em } h4 { font-size: 1em } h5, h6 { font-size: .95em }
        p, ul, ol, dl, table, pre, blockquote { margin: 0 0 1em; }
        ul, ol { padding-left: 1.5em; } li { margin: .2em 0; } li > ul, li > ol { margin: .2em 0; } li::marker { color: ${hex(p.accent)}; }
        a { color: ${hex(p.accent)}; } strong, b { font-weight: 700; }
        img { max-width: 100%; height: auto; display: block; margin: .8em auto; border-radius: 8px; }
        code, pre { font-family: Mono, monospace; font-size: .85em; background: ${hex(p.rule)}; border-radius: 6px; }
        code { padding: 1px 5px; } pre { padding: 12px; overflow-x: auto; } pre code { background: none; padding: 0 }
        blockquote { margin: 1em 0; padding-left: 14px; border-left: 3px solid ${hex(p.rule)}; color: ${hex(p.muted)}; }
        table { border-collapse: collapse; display: block; width: max-content; max-width: 100%; overflow-x: auto; }
        th, td { border: 1px solid ${hex(p.rule)}; padding: 7px 11px; text-align: left; vertical-align: top; }
        th { background: ${hex(p.rule)}; font-weight: 700; }
        hr { border: 0; border-top: 1px solid ${hex(p.rule)}; }
        </style></head><body>$body</body></html>"""
}

/** View | Edit, for files that read one way and are written another (Markdown, HTML). */
@Composable
private fun ModeSwitch(editing: Boolean, onView: () -> Unit, onEdit: () -> Unit) {
    val c = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Row(
        Modifier.padding(end = 4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.surfaceContainerHighest).padding(3.dp),
    ) {
        val viewLabel = stringResource(R.string.viewer_view)
        val editLabel = stringResource(R.string.common_edit)
        listOf(false to viewLabel, true to editLabel).forEach { (mode, label) ->
            val on = editing == mode
            Text(
                label, style = MaterialTheme.typography.labelLarge, color = if (on) c.onSecondaryContainer else c.onSurfaceVariant,
                modifier = Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(if (on) c.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { if (!on) { if (mode) onEdit() else onView() } }.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}
