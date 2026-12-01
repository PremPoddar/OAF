package com.prempoddar.oaf.ui.viewers.pdf

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import com.prempoddar.oaf.io.DocSource
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.PdfCraftHost
import kotlinx.coroutines.Dispatchers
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
    LaunchedEffect(source.uri) {
        // A content URI from a picker or another app is copied in while its permission lasts;
        // the engine works on real paths, and some providers stop handing their URI out later.
        val ready = withContext(Dispatchers.IO) { DocSource.received(activity, source.uri, source.mime) }
        vm.open(ready.file?.let { android.net.Uri.fromFile(it) } ?: ready.uri)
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
