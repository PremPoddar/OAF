package com.prempoddar.oaf.ui.viewers.pdf

import com.prempoddar.oaf.R

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.viewers.ViewerError
import com.prempoddar.oaf.ui.viewers.openElsewhere
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.OpenDocument
import io.github.artcraftandroid.pdfcraft.ui.PdfCraftHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * OAF's PDF viewer: PdfCraft's own viewer, with the document OAF was given. The view model opens
 * the file (asking for its password when it has one) and saves it back where it came from.
 */
@Composable
fun PdfScreen(source: DocSource, onBack: () -> Unit) {
    // The view model lives as long as the activity (as in PdfCraft's own app), so saving a
    // document goes on even after this screen has gone.
    val activity = LocalContext.current.activity() ?: return
    val vm: AppViewModel = remember(activity) {
        ViewModelProvider(activity, activity.defaultViewModelProviderFactory).get(AppViewModel::class.java)
    }
    val key = source.uri.toString()
    var restoredDoc by remember(key) { mutableStateOf<OpenDocument?>(null) }
    LaunchedEffect(source.uri) {
        vm.clearOpenError()
        val savedPage = runCatching { AppGraph.prefs.position(key) }.getOrDefault(0)
        val previous = vm.document
        // A content URI from a picker or another app is copied in while its permission lasts;
        // the engine works on real paths, and some providers stop handing their URI out later.
        val ready = withContext(Dispatchers.IO) { DocSource.received(activity, source.uri, source.mime) }
        if (ready.size == 0L || ready.file?.length() == 0L) {
            // English sentinel: ViewerError matches it and shows the localized reason.
            vm.reportOpenError("This file is empty (0 B)")
            return@LaunchedEffect
        }
        vm.open(ready.file?.let { android.net.Uri.fromFile(it) } ?: ready.uri)
        val doc = snapshotFlow { vm.document }.first { it != null && it !== previous } ?: return@LaunchedEffect
        val page = savedPage.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
        if (doc.viewer.currentPage != page) {
            vm.pendingPage = page
            vm.pendingSpot = null
            if (doc.viewer.viewW > 0f) {
                doc.viewer.goToPage(page)
                vm.pendingPage = null
            }
        } else {
            vm.pendingPage = null
            vm.pendingSpot = null
        }
        restoredDoc = doc
    }
    LaunchedEffect(key, restoredDoc) {
        val doc = restoredDoc ?: return@LaunchedEffect
        snapshotFlow { if (vm.pendingPage == null) doc.viewer.currentPage else null }
            .distinctUntilChanged()
            .collect { page -> if (page != null) runCatching { AppGraph.prefs.savePosition(key, page) } }
    }
    val error = vm.openError
    if (error != null) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ViewerError(
                name = source.name, reason = error,
                onOpenWith = { openElsewhere(activity, source) },
                onBack = onBack,
            )
        }
        return
    }
    PdfCraftHost(vm, onClose = {
        // Unsaved changes are offered as Save, Discard or Cancel before OAF's screen goes away.
        vm.requestClose { onBack() }
    })
}

/** The activity the screen is in, however many contexts wrap it. */
private fun Context.activity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
