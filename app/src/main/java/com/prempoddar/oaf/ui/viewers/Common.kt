package com.prempoddar.oaf.ui.viewers

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.design.tap

/** Hands the file to another app: "open with…". */
fun openElsewhere(context: Context, source: DocSource) {
    val uri: Uri = source.file?.let { FileProvider.getUriForFile(context, context.packageName + ".files", it) } ?: source.uri
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, source.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, "Open ${source.name} with"))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No other app can open this", Toast.LENGTH_SHORT).show()
    }
}

fun shareSource(context: Context, source: DocSource) {
    val uri: Uri = source.file?.let { FileProvider.getUriForFile(context, context.packageName + ".files", it) } ?: source.uri
    context.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(source.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share ${source.name}"),
    )
}

/** Plain words for a viewer failure, keeping the original error for the Details toggle. */
fun viewerErrorReason(raw: String?): String {
    val text = raw?.trim().orEmpty()
    val lower = text.lowercase()
    return when {
        text == "This file is empty (0 B)" -> text
        lower.contains("zip file is empty") || lower.contains("zip end header not found") -> "This file is empty or incomplete."
        lower.contains("not a readable pdf") || lower.contains("page tree") || lower.contains("cross-reference") || lower.contains("parse document failed") -> "This file isn't a readable PDF. It may be damaged."
        lower.contains("doesn't know this kind of archive") || lower.contains("unknown archive") -> "OAF doesn't know this kind of archive."
        lower.contains("password") -> "This file needs a password."
        lower.contains("source error") -> "OAF couldn't read this file."
        lower.contains("out of memory") -> "This file is too big to open."
        lower.contains("permission") || lower.contains("not allowed") || lower.contains("security") -> "OAF isn't allowed to read this file."
        lower.contains("no such file") || lower.contains("file not found") || lower.contains("moved") || lower.contains("doesn't exist") -> "This file couldn't be found."
        else -> "OAF couldn't open this file."
    }
}

/** One failure block for every viewer: the file name, a plain reason, details and a way out. */
@Composable
fun ViewerError(name: String, reason: String?, onOpenWith: (() -> Unit)? = null, onBack: (() -> Unit)? = null) {
    var details by remember { mutableStateOf(false) }
    val message = remember(reason) { viewerErrorReason(reason) }
    val raw = reason?.trim().orEmpty()
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
            Text(name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (raw.isNotEmpty() && raw != message) {
                TextButton(onClick = tap { details = !details }) { Text(if (details) "Hide details" else "Details") }
                if (details) Text(raw, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (onOpenWith != null) Button(onClick = tap(onOpenWith), modifier = Modifier.fillMaxWidth()) { Text("Open with another app") }
            if (onBack != null) OutlinedButton(onClick = tap(onBack), modifier = Modifier.fillMaxWidth()) { Text("Back") }
        }
    }
}
