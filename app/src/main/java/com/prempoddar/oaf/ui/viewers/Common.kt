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
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import com.prempoddar.oaf.R
import androidx.core.content.FileProvider
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.design.tap

/** Hands the file to another app: "open with…". */
fun openElsewhere(context: Context, source: DocSource) {
    val uri: Uri = source.file?.let { FileProvider.getUriForFile(context, context.packageName + ".files", it) } ?: source.uri
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, source.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.viewer_open_file_with, source.name)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.viewer_no_app_can_open, Toast.LENGTH_SHORT).show()
    }
}

fun shareSource(context: Context, source: DocSource) {
    val uri: Uri = source.file?.let { FileProvider.getUriForFile(context, context.packageName + ".files", it) } ?: source.uri
    context.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(source.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), context.getString(R.string.viewer_share_file, source.name)),
    )
}

/** Plain words for a viewer failure, keeping the original error for the Details toggle. */
@StringRes
fun viewerErrorReason(raw: String?): Int {
    val text = raw?.trim().orEmpty()
    val lower = text.lowercase()
    return when {
        text == "This file is empty (0 B)" -> R.string.viewer_error_empty_file
        lower.contains("zip file is empty") || lower.contains("zip end header not found") -> R.string.viewer_error_empty_or_incomplete
        lower.contains("not a readable pdf") || lower.contains("page tree") || lower.contains("cross-reference") || lower.contains("parse document failed") -> R.string.viewer_error_not_readable_pdf
        lower.contains("doesn't know this kind of archive") || lower.contains("unknown archive") -> R.string.viewer_error_unknown_archive
        lower.contains("password") -> R.string.viewer_error_needs_password
        lower.contains("source error") -> R.string.viewer_error_couldnt_read
        lower.contains("out of memory") -> R.string.viewer_error_too_big
        lower.contains("permission") || lower.contains("not allowed") || lower.contains("security") -> R.string.viewer_error_not_allowed
        lower.contains("no such file") || lower.contains("file not found") || lower.contains("moved") || lower.contains("doesn't exist") -> R.string.viewer_error_not_found
        else -> R.string.viewer_error_couldnt_open
    }
}

/** One failure block for every viewer: the file name, a plain reason, details and a way out. */
@Composable
fun ViewerError(name: String, reason: String?, onOpenWith: (() -> Unit)? = null, onBack: (() -> Unit)? = null) {
    var details by remember { mutableStateOf(false) }
    val message = stringResource(viewerErrorReason(reason))
    val raw = reason?.trim().orEmpty()
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
            Text(name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (raw.isNotEmpty() && raw != message) {
                TextButton(onClick = tap { details = !details }) { Text(if (details) stringResource(R.string.viewer_hide_details) else stringResource(R.string.common_details)) }
                if (details) Text(raw, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (onOpenWith != null) Button(onClick = tap(onOpenWith), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.viewer_open_with_another_app)) }
            if (onBack != null) OutlinedButton(onClick = tap(onBack), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.common_back)) }
        }
    }
}
