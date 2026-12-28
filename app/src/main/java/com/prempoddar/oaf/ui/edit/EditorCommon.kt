package com.prempoddar.oaf.ui.edit

import com.prempoddar.oaf.ui.design.tap
import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.edit.EditGeometry
import com.prempoddar.oaf.files.FileOps
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.browser.openWith
import com.prempoddar.oaf.ui.browser.share
import java.io.File

/** Where an edited copy goes: beside the original, or in Downloads/OAF Edits when that isn't a plain file. */
fun outputFor(source: DocSource, ext: String): File {
    val dir = source.file?.parentFile?.takeIf { it.canWrite() }
        ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OAF Edits").apply { mkdirs() }
    return FileOps.freeName(dir, EditGeometry.editedName(source.name, ext))
}

/** Adds [file] to Android's media index, then refreshes OAF's lists once it's there. */
fun announce(context: android.content.Context, file: File) =
    android.media.MediaScannerConnection.scanFile(context.applicationContext, arrayOf(file.path), null) { _, _ -> com.prempoddar.oaf.AppGraph.clipboard.changed() }

/** A folder as people know it: "Internal storage › DCIM › Camera". */
fun shownPath(dir: File?): String = shownPath(dir, "Internal storage")

/** [shownPath] with the storage name in the phone's language. */
fun shownPath(context: android.content.Context, dir: File?): String =
    shownPath(dir, context.getString(R.string.editor_internal_storage))

private fun shownPath(dir: File?, internalStorage: String): String {
    dir ?: return "OAF"
    val path = dir.path.trimEnd('/')
    val root = (listOf("/sdcard", "/storage/self/primary", "/storage/emulated/0") + Environment.getExternalStorageDirectory().path.trimEnd('/'))
        .firstOrNull { path == it || path.startsWith("$it/") }
        ?: return dir.path
    val rel = path.removePrefix(root).trim('/')
    return (listOf(internalStorage) + rel.split('/').filter { it.isNotEmpty() }).joinToString(" › ")
}

@Composable
fun EditorBar(title: String, onClose: () -> Unit, action: String, enabled: Boolean, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = tap(onClose)) { Icon(Icons.Rounded.Close, stringResource(R.string.editor_close_editor)) }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Button(onClick = tap(onAction), enabled = enabled, modifier = Modifier.padding(end = 8.dp)) { Text(action) }
    }
}

/** Progress while saving, then where the copy went with ways to use it. */
@Composable
fun ExportDialog(progress: Float?, saved: File?, error: String?, onCancel: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    // Galleries, and OAF's own Images and Videos, list what Android's media index knows about:
    // a new file shows up there only once it's been added.
    androidx.compose.runtime.LaunchedEffect(saved) { if (saved != null) announce(context, saved) }
    AlertDialog(
        onDismissRequest = { if (saved != null || error != null) onDone() },
        icon = if (saved != null) ({ Icon(Icons.Rounded.CheckCircle, null) }) else null,
        title = { Text(when { error != null -> stringResource(R.string.editor_couldnt_save); saved != null -> stringResource(R.string.editor_saved); else -> stringResource(R.string.editor_saving) }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    error != null -> Text(error)
                    saved != null -> Text(stringResource(R.string.editor_saved_in, saved.name, shownPath(context, saved.parentFile)))
                    progress != null -> {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                    else -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            when {
                saved != null -> Row {
                    TextButton(onClick = tap { share(context, saved) }) { Text(stringResource(R.string.common_share)) }
                    TextButton(onClick = tap { openWith(context, saved) }) { Text(stringResource(R.string.common_open)) }
                    TextButton(onClick = tap(onDone)) { Text(stringResource(R.string.common_done)) }
                }
                error != null -> TextButton(onClick = tap(onDone)) { Text(stringResource(R.string.common_ok)) }
                else -> TextButton(onClick = tap(onCancel)) { Text(stringResource(R.string.common_cancel)) }
            }
        },
    )
}
