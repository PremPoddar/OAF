package com.prempoddar.oaf.ui.update

import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.prempoddar.oaf.files.Installer
import com.prempoddar.oaf.ui.browser.humanSize
import com.prempoddar.oaf.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Offers a newer release, downloads it and hands it to Android's installer. */
@Composable
fun UpdateDialog(update: Updater.Update, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var download by remember(update) { mutableStateOf<Updater.Download?>(null) }
    var progress by remember(update) { mutableFloatStateOf(0f) }
    var error by remember(update) { mutableStateOf<String?>(null) }
    var allowed by remember { mutableStateOf(Installer.allowed(context)) }
    LifecycleResumeEffect(Unit) { allowed = Installer.allowed(context); onPauseOrDispose { } }

    LaunchedEffect(download) {
        val d = download ?: return@LaunchedEffect
        while (true) {
            val p = withContext(Dispatchers.IO) { Updater.progress(context, d.id) }
            when (p.status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val problem = withContext(Dispatchers.IO) { Updater.verify(context, d.file, update) }
                    if (problem != null) {
                        error = problem
                        download = null
                    } else {
                        Installer.openInstaller(context, d.file)
                        onDismiss()
                    }
                    return@LaunchedEffect
                }
                DownloadManager.STATUS_FAILED -> {
                    error = "The download didn't finish. Try again."
                    download = null
                    return@LaunchedEffect
                }
                else -> progress = if (p.total > 0) p.done.toFloat() / p.total else 0f
            }
            delay(400)
        }
    }

    AlertDialog(
        onDismissRequest = {
            download?.let { Updater.cancel(context, it) }
            download = null
            onDismiss()
        },
        title = { Text("OAF ${update.versionName} is available") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (download != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        buildString {
                            append("${(progress * 100).roundToInt()}%")
                            if (update.size > 0) append(" of ${humanSize(update.size)}")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        "You have ${Updater.installedName(context)}." +
                            if (update.size > 0) " This update is ${humanSize(update.size)}." else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!allowed) {
                        Text(
                            "Allow OAF to install apps, then tap Update.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                TextButton(
                    onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.NOTES))) } },
                    contentPadding = PaddingValues(0.dp),
                ) { Text("What's new") }
            }
        },
        confirmButton = {
            if (download != null) {
                TextButton(onClick = { Updater.cancel(context, download!!); download = null }) { Text("Cancel") }
            } else {
                Button(onClick = {
                    if (!Installer.allowed(context)) {
                        Installer.openPermission(context)
                        return@Button
                    }
                    runCatching { Updater.download(context, update) }
                        .onSuccess { download = it; error = null }
                        .onFailure { error = "Couldn't start the download." }
                }) { Text("Update") }
            }
        },
        dismissButton = {
            if (download == null) TextButton(onClick = onDismiss) { Text("Later") }
        },
    )
}
