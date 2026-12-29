package com.prempoddar.oaf.ui.viewers

import android.content.ActivityNotFoundException
import android.content.ClipData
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
import com.prempoddar.oaf.data.SysText
import com.prempoddar.oaf.io.DocSource
import io.github.artcraftandroid.pdfcraft.R as PdfR
import com.prempoddar.oaf.ui.design.tap

/** Hands the file to another app: "open with…". */
fun openElsewhere(context: Context, source: DocSource) {
    val uri: Uri = source.file?.let { FileProvider.getUriForFile(context, context.packageName + ".files", it) } ?: source.uri
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, source.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newUri(context.contentResolver, source.name, uri) }
    try {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.viewer_open_file_with, source.name)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.viewer_no_app_can_open, Toast.LENGTH_SHORT).show()
    }
}

fun shareSource(context: Context, source: DocSource) {
    val uri: Uri = source.file?.let { FileProvider.getUriForFile(context, context.packageName + ".files", it) } ?: source.uri
    context.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(source.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newUri(context.contentResolver, source.name, uri) }, context.getString(R.string.viewer_share_file, source.name)),
    )
}

/**
 * Plain words for a viewer failure, keeping the original error for the Details toggle.
 * Our own messages arrive already translated, so they are matched against the string
 * resources themselves (in whatever language they were produced); the English phrases
 * below are for libraries' errors, which stay English.
 */
@StringRes
fun viewerErrorReason(raw: String?): Int {
    val text = raw?.trim().orEmpty()
    val lower = text.lowercase()
    // A message that is already one of the plain reasons, in the current language.
    val known = listOf(
        R.string.viewer_error_empty_file to "This file is empty (0 B)",
        R.string.viewer_error_empty_or_incomplete to "This file is empty or incomplete.",
        R.string.viewer_error_not_readable_pdf to "This file isn't a readable PDF. It may be damaged.",
        R.string.viewer_error_unknown_archive to "OAF doesn't know this kind of archive.",
        R.string.viewer_error_needs_password to "This file needs a password.",
        R.string.viewer_error_couldnt_read to "OAF couldn't read this file.",
        R.string.viewer_error_too_big to "This file is too big to open.",
        R.string.viewer_error_not_allowed to "OAF isn't allowed to read this file.",
        R.string.viewer_error_not_found to "This file couldn't be found.",
        R.string.viewer_error_couldnt_open to "OAF couldn't open this file.",
    ).firstOrNull { (res, english) -> text == SysText.get(res, english) }?.first
    if (known != null) return known
    val ours = listOf(
        Triple(R.string.sys_archive_password_wrong, "That password didn't work", R.string.viewer_error_needs_password),
        Triple(R.string.sys_archive_password_protected, "This archive is password protected", R.string.viewer_error_needs_password),
        Triple(R.string.sys_archive_couldnt_read_zip, "Couldn't read this ZIP", R.string.viewer_error_couldnt_read),
        Triple(R.string.sys_archive_couldnt_read_rar, "Couldn't read this RAR", R.string.viewer_error_couldnt_read),
        Triple(R.string.sys_archive_rar5, "This RAR uses the RAR5 format, which OAF can't open yet", R.string.viewer_error_unknown_archive),
        Triple(R.string.sys_empty_document, "Empty document", R.string.viewer_error_empty_or_incomplete),
        Triple(R.string.sys_not_epub_container, "Not an EPUB (no container)", R.string.viewer_error_couldnt_read),
        Triple(R.string.sys_epub_no_chapters, "This EPUB has no readable chapters", R.string.viewer_error_couldnt_read),
        Triple(PdfR.string.common_wrong_password, "The password is incorrect.", R.string.viewer_error_needs_password),
        Triple(PdfR.string.files_error_needs_password, "This document is protected by a password.", R.string.viewer_error_needs_password),
        Triple(PdfR.string.common_file_unreadable, "The file couldn't be read.", R.string.viewer_error_couldnt_read),
        Triple(PdfR.string.msg_file_moved, "This file has been moved or deleted.", R.string.viewer_error_not_found),
        Triple(PdfR.string.msg_file_access_lost, "PdfCraft can't open this file any more. Open it again from the app it's in, or with Open file.", R.string.viewer_error_not_allowed),
    ).firstOrNull { (res, english, _) -> text == SysText.get(res, english) }?.third
    if (ours != null) return ours
    return when {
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
