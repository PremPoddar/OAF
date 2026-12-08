package com.prempoddar.oaf.ui.pdf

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
val PdfTool.title: String
    get() = when (this) {
        PdfTool.Compress -> "Compress"
        PdfTool.Protect -> "Set password"
        PdfTool.Unprotect -> "Remove password"
        PdfTool.Combine -> "Combine"
        PdfTool.Split -> "Split"
        PdfTool.Watermark -> "Watermark"
        PdfTool.Flatten -> "Flatten"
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
                        result = PdfToolResult.Failed("${files[r.index].name} could not be added.")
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
                if (tool == PdfTool.Combine) "${files.getOrNull(a.index)?.name ?: "The file"} could not be added."
                else "The password was not accepted.",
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
            "This PDF is already as small as it gets."
        custom && target != null && !sizeOk ->
            "Choose a size between ${humanSize(floor)} and ${humanSize(current - 1)}."
        else -> PdfToolRunner.validate(tool, options(), current)
    }
    val enough = if (tool == PdfTool.Combine) files.size >= 2 else files.isNotEmpty()
    val ready = enough && sizeOk && problem == null &&
        (!custom || (target != null && (sizes.isNotEmpty() || !measuring))) &&
        (tool != PdfTool.Protect || newPassword == confirmPassword)

    if (picking) {
        OafPicker(
            title = if (tool == PdfTool.Combine) "Add PDFs" else "Choose a PDF",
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
        tool.title, onBack = onBack,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                BigButton(
                    tool.title, onClick = { launch(options()) }, modifier = Modifier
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
                    SettingsGroup("Files") {
                        files.forEachIndexed { index, picked ->
                            SettingsRow(
                                picked.name, picked.size.takeIf { it > 0 }?.let { humanSize(it) },
                                Icons.Rounded.Description,
                            ) {
                                IconButton(onClick = tap { files.removeAt(index); passwords.removeAt(index) }) {
                                    Icon(Icons.Rounded.Close, "Remove ${picked.name}")
                                }
                            }
                        }
                        SettingsRow(
                            if (files.isEmpty()) "Add files" else "Add more files", "Up to 12 PDFs", Icons.Rounded.Add,
                            enabled = files.size < 12,
                            onClick = { picking = true },
                        ) { }
                    }
                } else {
                    SettingsGroup("File") {
                        if (files.isEmpty()) {
                            SettingsRow("Choose a PDF", null, Icons.Rounded.Add, onClick = { picking = true }) { }
                        } else {
                            SettingsRow(
                                files[0].name, files[0].size.takeIf { it > 0 }?.let { humanSize(it) },
                                Icons.Rounded.Description,
                            ) {
                                IconButton(onClick = tap { files.clear(); passwords.clear() }) {
                                    Icon(Icons.Rounded.Close, "Remove ${files[0].name}")
                                }
                            }
                        }
                    }
                }
            }
            if (tool == PdfTool.Compress) item {
                val sourceSize = current.takeIf { it != Long.MAX_VALUE }
                val chosenSummary = when {
                    sourceSize == null -> "Pick a PDF first"
                    target != null -> "Target ${humanSize(target)}"
                    else -> "Pick an exact target"
                }
                SettingsGroup("Compression") {
                    CompressionLevel(0, "High", "Smallest file, softer images", level, { level = it; custom = false }, sizes[0], measuring, sourceSize)
                    CompressionLevel(1, "Medium", "Balanced size and quality", level, { level = it; custom = false }, sizes[1], measuring, sourceSize)
                    CompressionLevel(2, "Low", "Keeps the most detail", level, { level = it; custom = false }, sizes[2], measuring, sourceSize)
                    CompressionLevel(3, "Chosen size", chosenSummary, level, { level = it; custom = it == 3 })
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
                SettingsGroup("Password") {
                    PillTextField(
                        newPassword, { newPassword = it }, "New password",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        supporting = "At least 6 printable characters",
                        isError = newPassword.isNotEmpty() && newPassword.length < 6,
                    )
                    PillTextField(
                        confirmPassword, { confirmPassword = it }, "Repeat it",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        isError = confirmPassword.isNotEmpty() && confirmPassword != newPassword,
                    )
                }
            }
            if (tool == PdfTool.Unprotect) item {
                SettingsGroup("Password") {
                    PillTextField(
                        openPassword, { openPassword = it }, "Password (if the file needs one)",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            }
            if (tool == PdfTool.Watermark) item {
                SettingsGroup("Text") {
                    PillTextField(
                        watermarkText, { watermarkText = it }, "Watermark",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (problem != null) item {
                Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            item {
                Text(
                    "Saved to ${shownPath(PdfToolRunner.outputDir(context))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (busy) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Working…") },
            text = { CircularProgressIndicator(Modifier.size(36.dp)) },
            confirmButton = {},
        )
    }

    ask?.let { a ->
        var typed by remember(a) { mutableStateOf("") }
        val name = files.getOrNull(a.index)?.name ?: "the file"
        val owner = ownerAsked[a.index] == true
        AlertDialog(
            onDismissRequest = { answer(null) },
            title = { Text(if (owner) "Permissions password needed" else "Password needed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            !owner -> "$name is protected. Enter its password to go on."
                            tool == PdfTool.Combine -> "$name does not let its pages be copied. Enter its permissions password to go on."
                            else -> "$name needs its permissions password. Enter it to go on."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    PillTextField(
                        typed, { typed = it }, "Password", visualTransformation = PasswordVisualTransformation(),
                        isError = a.wrong,
                        supporting = if (a.wrong) "Wrong password. Try again." else null,
                    )
                }
            },
            confirmButton = { TextButton(onClick = tap { answer(typed) }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = tap { answer(null) }) { Text("Cancel") } },
        )
    }

    result?.let { r ->
        when (r) {
            is PdfToolResult.Saved -> AlertDialog(
                onDismissRequest = { result = null },
                title = { Text(if (r.files.size == 1) "Saved" else "Saved ${r.files.size} files") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        r.files.forEach { f ->
                            Text("${f.name} · ${humanSize(f.length())}", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (tool == PdfTool.Compress && current != Long.MAX_VALUE) {
                            Text("Was ${humanSize(current)}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("In ${shownPath(PdfToolRunner.outputDir(context))}", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    Row {
                        if (r.files.size == 1) TextButton(onClick = tap { openWith(context, r.files.first()) }) { Text("Open") }
                        TextButton(onClick = tap { shareAll(context, r.files) }) { Text("Share") }
                        TextButton(onClick = tap { result = null }) { Text("Done") }
                    }
                },
            )
            is PdfToolResult.Failed -> AlertDialog(
                onDismissRequest = { result = null },
                title = { Text("Couldn't do that") },
                text = { Text(r.message) },
                confirmButton = { TextButton(onClick = tap { result = null }) { Text("OK") } },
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
        size != null && sourceSize != null && size >= sourceSize -> "$summary · No smaller"
        size != null -> "$summary · ${humanSize(size)}"
        measuring && sourceSize != null -> "$summary · Measuring..."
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
            Text("Target size", style = MaterialTheme.typography.titleSmall, color = s.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            when {
                original == null -> {
                    Text("Pick a PDF first", style = MaterialTheme.typography.headlineMedium, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("Then slide to the size you want.", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                measuring -> {
                    Text("Measuring...", style = MaterialTheme.typography.headlineMedium, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("Finding the smallest size this PDF can make.", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                !possible || target == null -> {
                    Text("No smaller size", style = MaterialTheme.typography.headlineMedium, color = s.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("This PDF is already as small as it gets.", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
                else -> {
                    Text(humanSize(target), style = MaterialTheme.typography.headlineMedium, color = s.primary)
                    Spacer(Modifier.height(8.dp))
                    Slider(value = fraction, onValueChange = sliding { onFraction(it) })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Smallest ${humanSize(floor)}", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                        Text("Original ${humanSize(original)}", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("It gets as close as the PDF allows.", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
            }
        }
    }
}
