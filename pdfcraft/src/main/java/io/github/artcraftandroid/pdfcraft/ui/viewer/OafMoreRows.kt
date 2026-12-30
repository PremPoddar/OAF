package io.github.artcraftandroid.pdfcraft.ui.viewer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.text
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.OpenDocument
import io.github.artcraftandroid.pdfcraft.ui.PdfDialog
import io.github.artcraftandroid.pdfcraft.ui.LucideIcons
import io.github.artcraftandroid.pdfcraft.ui.PdfField
import io.github.artcraftandroid.pdfcraft.ui.SheetRow

/**
 * OAF's extra PDF features, shown as rows in PdfCraft's More sheet: watermark, flattening a form,
 * splitting a document into one page per file, and handing it to another app.
 */
@Composable
fun OafMoreRows(vm: AppViewModel, doc: OpenDocument, close: () -> Unit) {
    if (doc.locked) return
    val context = LocalContext.current

    // Watermark
    var watermarkText by remember(doc) { mutableStateOf("") }
    var watermarkOpen by remember(doc) { mutableStateOf(false) }
    if (watermarkOpen) {
        PdfDialog(
            onDismiss = { watermarkOpen = false },
            title = text(R.string.oaf_watermark),
            confirm = text(R.string.common_ok),
            onConfirm = {
                if (watermarkText.isNotBlank()) vm.runTool(doc, "doc_watermark", mapOf("text" to watermarkText))
                watermarkOpen = false
            },
            dismiss = text(R.string.common_cancel),
        ) {
            PdfField(watermarkText, { watermarkText = it }, text(R.string.oaf_watermark_hint))
        }
    }
    SheetRow(LucideIcons.Stamp, text(R.string.oaf_watermark), { close(); watermarkOpen = true })

    // Flatten the form's fields into ordinary page content.
    SheetRow(LucideIcons.Layers, text(R.string.oaf_flatten_form), {
        close()
        vm.runTool(doc, "doc_flatten", mapOf("comments" to false, "fields" to true))
    })

    // Split into one file per page.
    SheetRow(LucideIcons.Scissors, text(R.string.oaf_split_pages), {
        close()
        vm.runTool(doc, "doc_split", mapOf("every" to 1, "out_dir" to vm.files.createdDir.absolutePath))
    })

    // Hand the file to another app.
    SheetRow(LucideIcons.Share2, text(R.string.oaf_open_with), {
        close()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", doc.file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(Intent.createChooser(intent, "Open ${doc.name} with"))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No other app can open this", Toast.LENGTH_SHORT).show()
        }
    })
}
