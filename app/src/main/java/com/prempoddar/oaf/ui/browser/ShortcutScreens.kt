package com.prempoddar.oaf.ui.browser

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.scan.Scanner
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import java.io.File

@Composable
fun RecentsScreen(onOpen: (DocSource) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    ExpressiveScaffold("Recents", onBack = onBack) { pad ->
        if (settings.recents.isEmpty()) {
            EmptyState(
                Icons.Rounded.History, "No recent files", "Files you open show up here.",
                Modifier.fillMaxSize().padding(pad),
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp)) {
                item {
                    SettingsGroup {
                        settings.recents.forEach { r ->
                            val kind = runCatching { FileKind.valueOf(r.kind) }.getOrDefault(FileKind.UNKNOWN)
                            SettingsRow(r.name, kind.label, Icons.Rounded.History, onClick = {
                                val uri = Uri.parse(r.uri)
                                val file = if (uri.scheme == "file") uri.path?.let(::File) else null
                                onOpen(file?.let(DocSource::fromFile) ?: DocSource.fromUri(context, uri))
                            }) { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
}

/** Opened from the Scan launcher shortcut: starts Android's document scanner straight away. */
@Composable
fun ScanShortcutScreen(onOpen: (DocSource) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scan = Scanner.rememberScan { uri ->
        if (uri == null) {
            Toast.makeText(context, "The scanner isn't available on this phone", Toast.LENGTH_LONG).show()
            onDone()
        } else onOpen(DocSource.fromUri(context, uri, "application/pdf"))
    }
    LaunchedEffect(Unit) { scan() }
    BackHandler(onBack = onDone)
    ExpressiveScaffold("Scan document", onBack = onDone) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text("Opening the scanner…", modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}
