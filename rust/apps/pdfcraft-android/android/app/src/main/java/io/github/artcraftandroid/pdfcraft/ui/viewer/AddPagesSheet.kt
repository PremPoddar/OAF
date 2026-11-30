package io.github.artcraftandroid.pdfcraft.ui.viewer

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.LucideIcons
import io.github.artcraftandroid.pdfcraft.ui.OpenDocument
import io.github.artcraftandroid.pdfcraft.ui.PdfSheet
import io.github.artcraftandroid.pdfcraft.ui.SheetRow

/** Pages go in after the page being read (1-based). */
@Composable
fun AddPagesSheet(vm: AppViewModel, doc: OpenDocument) {
    val ctl = doc.controller
    val at = minOf(doc.viewer.currentPage + 2, doc.info.pages.size + 1)
    PdfSheet(onDismiss = { ctl.sheet = ViewerSheet.None }, topReserve = TopBarHeight) {
        SheetRow(LucideIcons.FileScan, stringResource(R.string.add_pages_scan), {
            ctl.sheet = ViewerSheet.None
            vm.insertScanAt = doc to at
            vm.startScan()
        })
        SheetRow(LucideIcons.Image, stringResource(R.string.add_pages_photos), {
            ctl.sheet = ViewerSheet.None
            vm.pickPhotosForPages(doc, at)
        })
        SheetRow(LucideIcons.FilePlus2, stringResource(R.string.add_pages_file), {
            ctl.sheet = ViewerSheet.None
            vm.pickInsertFile(doc, at)
        })
    }
}
