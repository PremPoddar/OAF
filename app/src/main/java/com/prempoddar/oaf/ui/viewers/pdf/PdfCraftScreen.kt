package com.prempoddar.oaf.ui.viewers.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.prempoddar.oaf.io.DocSource
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.PdfCraftHost

/**
 * OAF's PDF viewer: PdfCraft's own viewer, with the document OAF was given. The view model opens
 * the file (asking for its password when it has one) and saves it back where it came from.
 */
@Composable
fun PdfScreen(source: DocSource, onBack: () -> Unit) {
    val vm: AppViewModel = viewModel()
    LaunchedEffect(source.uri) { vm.open(source.uri) }
    PdfCraftHost(vm, onClose = {
        // The document is saved (or offered as a copy) before OAF's screen goes away.
        vm.closeDocument()
        onBack()
    })
}
