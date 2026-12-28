package com.prempoddar.oaf.ui.pdf

import androidx.annotation.StringRes
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.pdf.PdfTool
import com.prempoddar.oaf.pdf.PdfToolOptions
import com.prempoddar.oaf.pdf.PdfToolResult
import com.prempoddar.oaf.pdf.PdfToolRunner
import com.prempoddar.oaf.ui.browser.humanSize
import com.prempoddar.oaf.ui.browser.openWith
import com.prempoddar.oaf.ui.browser.shareAll
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.design.sliding
import com.prempoddar.oaf.ui.design.tap
import com.prempoddar.oaf.ui.edit.announce
import com.prempoddar.oaf.ui.edit.shownPath
import io.github.artcraftandroid.pdfcraft.PdfCompression
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToLong

/** The name of the tool, as the Tools group shows it. */
@get:StringRes
val PdfTool.titleRes: Int
    get() = when (this) {
        PdfTool.Compress -> R.string.pdf_tool_compress
        PdfTool.Protect -> R.string.pdf_tool_set_password
        PdfTool.Unprotect -> R.string.pdf_tool_remove_password
        PdfTool.Combine -> R.string.pdf_tool_combine
        PdfTool.Split -> R.string.pdf_tool_split
        PdfTool.Watermark -> R.string.pdf_tool_watermark
        PdfTool.Flatten -> R.string.pdf_tool_flatten
    }

/**
 * One of the PDF tools, on a file the user picks: the tool's options, then it runs and says where
 * the result went. A file that needs a password asks for it and tries again.
 */
@Composable
fun PdfToolScreen(tool: PdfTool, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = remember { mutableStateListOf<DocSource>() }
    var level by remember { mutableIntStateOf(1) }
    var custom by remember { mutableStateOf(false) }
    /** Where the chosen size sits between the smallest target and the file's size, on a log scale.
     *  0.9 lands near half the file for the usual PDF, instead of near the minimum. */
    var fraction by remember { mutableFloatStateOf(0.9f) }
    /** Measured output sizes for the three presets, and whether the measuring is still going. */
    var sizes by remember { mutableStateOf<Map<Int, Long>>(emptyMap()) }
    var measuring by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var openPassword by remember { mutableStateOf("") }
    var ownerPassword by remember { mutableStateOf("") }
    var watermarkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<PdfToolResult?>(null) }
    var ask by remember { mutableStateOf<PdfToolResult.PasswordNeeded?>(null) }
    /** Which files are being asked for their permissions password, not their open one. */
    val ownerAsked = remember { mutableStateMapOf<Int, Boolean>() }
    val passwords = remember { mutableStateListOf<String?>() }

    fun add(file: File) {
        val source = DocSource.fromFile(file)
        if (files.none { it.uri == source.uri }) {
            files.add(source)
            passwords.add(null)
        }
    }

    val current = files.firstOrNull()?.size?.takeIf { it > 0 } ?: Long.MAX_VALUE
    // The slider stops at the smallest size the presets actually make, not at the engine's
    // theoretical 10 KB floor, so every target it offers can be reached.
    val floor = maxOf(PdfCompression.MIN_TARGET_BYTES, sizes.values.minOrNull() ?: PdfCompression.MIN_TARGET_BYTES)
    val canTarget = current != Long.MAX_VALUE && floor < current
    // The slider is logarithmic: the same drag covers a few KB and a few hundred MB usefully.
    val smallest = floor.toDouble()
    val largest = current.coerceAtLeast(floor + 1).toDouble()
    fun sizeAt(f: Float): Long =
        (smallest * (largest / smallest).pow(f.toDouble())).roundToLong()
            .coerceIn(floor, largest.toLong() - 1)
    val target = if (custom && canTarget) sizeAt(fraction) else null

    // The engine has no estimate, so try each preset for real and show the sizes as they arrive.
    LaunchedEffect(tool, files.firstOrNull()?.uri) {
        sizes = emptyMap()
        val source = files.firstOrNull()
        if (tool != PdfTool.Compress || source == null) {
            measuring = false
            return@LaunchedEffect
        }
        measuring = true
        try {
            val measured = withContext(Dispatchers.IO) {
                PdfToolRunner.measure(context, source.uri) { level, size -> sizes = sizes + (level to size) }
            }
            sizes = measured
        } finally {
            measuring = false
        }
    }

    fun options() = PdfToolOptions(
        level = level,
        targetBytes = target,
        password = openPassword.takeIf { it.isNotEmpty() },
        ownerPassword = ownerPassword.takeIf { it.isNotEmpty() },
        newPassword = newPassword.takeIf { it.isNotEmpty() },
        watermark = watermarkText.takeIf { it.isNotEmpty() },
        passwords = passwords.toList(),
    )

    fun launch(opts: PdfToolOptions) {
        if (busy || files.isEmpty()) return
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { PdfToolRunner.run(context, tool, files.map { it.uri }, opts) }
            busy = false
            when (r) {
                is PdfToolResult.Saved -> {
                    r.files.forEach { announce(context, it) }
                    result = r
                }
                is PdfToolResult.Failed -> result = r
                is PdfToolResult.PasswordNeeded -> {
                    if (tool == PdfTool.Combine && r.owner && ownerAsked[r.index] == true) {
                        // the permissions password didn't lift the restriction either
                        result = PdfToolResult.Failed(context.getString(R.string.pdf_combine_couldnt_add, files[r.index].name))
                    } else {
                        // a wrong answer to the permissions question keeps asking for it
                        ownerAsked[r.index] = r.owner || ownerAsked[r.index] == true
                        ask = r
                    }
                }
            }
        }
    }

    fun answer(password: String?) {
        val a = ask ?: return
        ask = null
        if (password == null) {
            result = PdfToolResult.Failed(
                if (tool == PdfTool.Combine) context.getString(R.string.pdf_combine_couldnt_add, files.getOrNull(a.index)?.name ?: context.getString(R.string.pdf_file_fallback_cap))
                else context.getString(R.string.pdf_password_not_accepted),
            )
            return
        }
        when {
            // the permissions password opens the file too, so it replaces the open one
            ownerAsked[a.index] == true -> {
                ownerPassword = password
                if (tool == PdfTool.Combine && a.index in passwords.indices) passwords[a.index] = password
            }
            tool == PdfTool.Combine -> if (a.index in passwords.indices) passwords[a.index] = password
            else -> openPassword = password
        }
        launch(options())
    }

    val sizeOk = !custom || target == null || PdfCompression.validTarget(target, current)
    val problem = when {
        custom && files.isNotEmpty() && current != Long.MAX_VALUE && !canTarget ->
            stringResource(R.string.pdf_already_smallest)
        custom && target != null && !sizeOk ->
            stringResource(R.string.pdf_choose_size_between, humanSize(floor), humanSize(current - 1))
        else -> PdfToolRunner.validate(context, tool, options(), current)
    }
    val enough = if (tool == PdfTool.Combine) files.size >= 2 else files.isNotEmpty()
    val ready = enough && sizeOk && problem == null &&
        (!custom || (target != null && (sizes.isNotEmpty() || !measuring))) &&
        (tool != PdfTool.Protect || newPassword == confirmPassword)

    if (picking) {
        OafPicker(
            title = if (tool == PdfTool.Combine) stringResource(R.string.pdf_add_pdfs) else stringResource(R.string.pdf_choose_pdf),
            multiple = tool == PdfTool.Combine,
            pdfOnly = true,
            onCancel = { picking = false },
            onDone = { chosen ->
                picking = false
                chosen.take(12 - files.size).forEach { add(it) }
            },
        )
        return
    }

    ExpressiveScaffold(
        stringResource(tool.titleRes), onBack = onBack,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                BigButton(
                    stringResource(tool.titleRes), onClick = { launch(options()) }, modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    enabled = ready && !busy,
                )
            }
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp,
                start = 16.dp, end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                if (tool == PdfTool.Combine) {
                    SettingsGroup(stringResource(R.string.pdf_files_group)) {
                        files.forEachIndexed { index, picked ->
                            SettingsRow(
                                picked.name, picked.size.takeIf { it > 0 }?.let { humanSize(it) },
                                Icons.Rounded.Description,
                            ) {
                                IconButton(onClick = tap { files.removeAt(index); passwords.removeAt(index) }) {
                                    Icon(Icons.Rounded.Close, stringResource(R.string.pdf_remove_file, picked.name))
                                }
                            }
                        }
                        SettingsRow(
                            if (files.isEmpty()) stringResource(R.string.pdf_picker_add_files) else stringResource(R.string.pdf_add_more_files), stringResource(R.string.pdf_up_to_12_pdfs), Icons.Rounded.Add,
                            enabled = files.size < 12,
                            onClick = { picking = true },
                        ) { }
                    }
                } else {
                    SettingsGroup(stringResource(R.string.pdf_file_group)) {
                        if (files.isEmpty()) {
                            SettingsRow(stringResource(R.string.pdf_choose_pdf), null, Icons.Rounded.Add, onClick = { picking = true }) { }
                        } else {
                            SettingsRow(
                                files[0].name, files[0].size.takeIf { it > 0 }?.let { humanSize(it) },
                                Icons.Rounded.Description,
                            ) {
                                IconButton(onClick = tap { files.clear(); passwords.clear() }) {
                                    Icon(Icons.Rounded.Close, stringResource(R.string.pdf_remove_file, files[0].name))
                                }
                            }
                        }
                    }
                }
            }
            if (tool == PdfTool.Compress) item {
                val sourceSize = current.takeIf { it != Long.MAX_VALUE }
                val chosenSummary = when {
                    sourceSize == null -> stringResource(R.string.pdf_pick_first)
                    target != null -> stringResource(R.string.pdf_target_summary, humanSize(target))
                    else -> stringResource(R.string.pdf_pick_exact_target)
                }
                SettingsGroup(stringResource(R.string.pdf_compression_group)) {
                    CompressionLevel(0, stringResource(R.string.pdf_level_high), stringResource(R.string.pdf_level_high_summary), level, { level = it; custom = false }, sizes[0], measuring, sourceSize)
                    CompressionLevel(1, stringResource(R.string.pdf_level_medium), stringResource(R.string.pdf_level_medium_summary), level, { level = it; custom = false }, sizes[1], measuring, sourceSize)
                    CompressionLevel(2, stringResource(R.string.pdf_level_low), stringResource(R.string.pdf_level_low_summary), level, { level = it; custom = false }, sizes[2], measuring, sourceSize)
                    CompressionLevel(3, stringResource(R.string.pdf_level_chosen), chosenSummary, level, { level = it; custom = it == 3 })
                }
            }
            if (tool == PdfTool.Compress && custom) item {
                TargetSizeCard(
                    target = target,
                    original = current.takeIf { it != Long.MAX_VALUE },
                    fraction = fraction,
                    onFraction = { fraction = it },
                    floor = floor,
                    measuring = measuring && sizes.isEmpty(),
                    possible = canTarget,
                )
            }
            if (tool == PdfTool.Protect) item {
                SettingsGroup(stringResource(R.string.pdf_password)) {
                    PillTextField(
                        newPassword, { newPassword = it }, stringResource(R.string.pdf_new_password),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        supporting = stringResource(R.string.pdf_password_hint),
                        isError = newPassword.isNotEmpty() && newPassword.length < 6,
                    )
                    PillTextField(
                        confirmPassword, { confirmPassword = it }, stringResource(R.string.pdf_repeat_password),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        isError = confirmPassword.isNotEmpty() && confirmPassword != newPassword,
                    )
                }
            }
            if (tool == PdfTool.Unprotect) item {
                SettingsGroup(stringResource(R.string.pdf_password)) {
                    PillTextField(
                        openPassword, { openPassword = it }, stringResource(R.string.pdf_password_if_needed),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            }
            if (tool == PdfTool.Watermark) item {
                SettingsGroup(stringResource(R.string.pdf_text_group)) {
                    PillTextField(
                        watermarkText, { watermarkText = it }, stringResource(R.string.pdf_tool_watermark),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (problem != null) item {
                Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            item {
                Text(
                    stringResource(R.string.pdf_saved_to, shownPath(context, PdfToolRunner.outputDir(context))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (busy) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.pdf_working)) },
            text = { CircularProgressIndicator(Modifier.size(36.dp)) },
            confirmButton = {},
        )
    }

    ask?.let { a ->
        var typed by remember(a) { mutableStateOf("") }
        val name = files.getOrNull(a.index)?.name ?: stringResource(R.string.pdf_file_fallback)
        val owner = ownerAsked[a.index] == true
        AlertDialog(
            onDismissRequest = { answer(null) },
            title = { Text(if (owner) stringResource(R.string.pdf_permissions_password_needed) else stringResource(R.string.pdf_password_needed)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            !owner -> stringResource(R.string.pdf_protected_prompt, name)
                            tool == PdfTool.Combine -> stringResource(R.string.pdf_no_copy_prompt, name)
                            else -> stringResource(R.string.pdf_permissions_prompt, name)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    PillTextField(
                        typed, { typed = it }, stringResource(R.string.pdf_password), visualTransformation = PasswordVisualTransformation(),
                        isError = a.wrong,
                        supporting = if (a.wrong) stringResource(R.string.pdf_wrong_password) else null,
                    )
                }
            },
            confirmButton = { TextButton(onClick = tap { answer(typed) }) { Text(stringResource(R.string.pdf_continue)) } },
            dismissButton = { TextButton(onClick = tap { answer(null) }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    result?.let { r ->
        when (r) {
            is PdfToolResult.Saved -> AlertDialog(
                onDismissRequest = { result = null },
                title = { Text(if (r.files.size == 1) stringResource(R.string.pdf_saved) else pluralStringResource(R.plurals.pdf_saved_count, r.files.size, r.files.size)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        r.files.forEach { f ->
                            Text("${f.name} · ${humanSize(f.length())}", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (tool == PdfTool.Compress && current != Long.MAX_VALUE) {
                            Text(stringResource(R.string.pdf_was_size, humanSize(current)), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(stringResource(R.string.pdf_in_folder, shownPath(context, PdfToolRunner.outputDir(context))), style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    Row {
                        if (r.files.size == 1) TextButton(onClick = tap { openWith(context, r.files.first()) }) { Text(stringResource(R.string.common_open)) }
                        TextButton(onClick = tap { shareAll(context, r.files) }) { Text(stringResource(R.string.common_share)) }
                        TextButton(onClick = tap { result = null }) { Text(stringResource(R.string.common_done)) }
                    }
                },
            )
            is PdfToolResult.Failed -> AlertDialog(
                onDismissRequest = { result = null },
                title = { Text(stringResource(R.string.pdf_couldnt_do)) },
                text = { Text(r.message) },
                confirmButton = { TextButton(onClick = tap { result = null }) { Text(stringResource(R.string.common_ok)) } },
            )
            is PdfToolResult.PasswordNeeded -> {}
        }
    }
}

@Composable
private fun CompressionLevel(
    value: Int,
    title: String,
    summary: String,
    selected: Int,
    onSelect: (Int) -> Unit,
    size: Long? = null,
    measuring: Boolean = false,
    sourceSize: Long? = null,
) {
    val s = MaterialTheme.colorScheme
    val detail = when {
        size != null && sourceSize != null && size >= sourceSize -> stringResource(R.string.pdf_detail_no_smaller, summary)
        size != null -> "$summary · ${humanSize(size)}"
        measuring && sourceSize != null -> stringResource(R.string.pdf_detail_measuring, summary)
        else -> summary
    }
    SettingsRow(
        title, detail,
        onClick = { if (value != selected) { Haptics.select(); onSelect(value) } },
        trailing = { RadioButton(selected = value == selected, onClick = null) },
        container = if (value == selected) s.primaryContainer.copy(alpha = 0.55f) else null,
    )
}

/** The chosen target on a log slider, between the smallest the tool can make and the original. */
@Composable
private fun TargetSizeCard(
    target: Long?,
    original: Long?,
    fraction: Float,
    onFraction: (Float) -> Unit,
    floor: Long,
    measuring: Boolean,
    possible: Boolean,
) {
    val s = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = s.surfaceContainer) {
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.pdf_target_size), style = MaterialTheme.typography.titleSmall, color = s.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            when {
                original == null -> {
                    Text(stringResource(R.string.pdf_pick_first), style = MaterialTheme.typography.headlineMedium, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.pdf_slide_to_size), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                measuring -> {
                    Text(stringResource(R.string.pdf_measuring), style = MaterialTheme.typography.headlineMedium, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.pdf_finding_smallest), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                !possible || target == null -> {
                    Text(stringResource(R.string.pdf_no_smaller_size), style = MaterialTheme.typography.headlineMedium, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.pdf_already_smallest), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                else -> {
                    Text(humanSize(target), style = MaterialTheme.typography.headlineMedium, color = s.primary)
                    Spacer(Modifier.height(8.dp))
                    Slider(value = fraction, onValueChange = sliding { onFraction(it) })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.pdf_smallest_size, humanSize(floor)), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                        Text(stringResource(R.string.pdf_original_size, humanSize(original)), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.pdf_as_close_as_possible), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
            }
        }
    }
}
