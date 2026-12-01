package com.prempoddar.oaf.ui.pdf

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.pdf.PdfTool
import com.prempoddar.oaf.pdf.PdfToolRunner
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * All the PDF tools in one place: making a PDF from the camera or photos, and changing one that
 * is already there. Each row opens the tool; the tool picks its file with OAF's own browser.
 */
@Composable
fun PdfToolsScreen(onOpen: (DocSource) -> Unit, onTool: (PdfTool) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scan = com.prempoddar.oaf.scan.Scanner.rememberScan { uri ->
        if (uri == null) Toast.makeText(context, "The scanner isn't available on this phone", Toast.LENGTH_LONG).show()
        else onOpen(DocSource.fromUri(context, uri, "application/pdf"))
    }
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File.createTempFile("pictures", ".pdf", context.cacheDir)
                    com.prempoddar.oaf.pdf.ImagesToPdf.make(context, uris, tmp)
                    com.prempoddar.oaf.scan.Scanner.keep(context, Uri.fromFile(tmp), "Pictures").also { tmp.delete() }
                }.getOrNull()
            }
            if (saved == null) Toast.makeText(context, "Couldn't make the PDF", Toast.LENGTH_LONG).show()
            else onOpen(DocSource.fromUri(context, saved, "application/pdf"))
        }
    }
    ExpressiveScaffold("PDF tools", onBack = onBack) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsGroup("Make a PDF") {
                    SettingsRow("Scan to PDF", "Pages from the camera, straightened and cleaned", Icons.Rounded.DocumentScanner, onClick = scan) { Chevron() }
                    SettingsRow(
                        "Pictures to PDF", "Choose photos; each becomes a page", Icons.Rounded.PictureAsPdf,
                        onClick = { pictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    ) { Chevron() }
                }
            }
            item {
                SettingsGroup("Change a PDF") {
                    toolRow("Compress", "Make a PDF smaller, or hit a size", Icons.Rounded.Compress, PdfTool.Compress, onTool)
                    toolRow("Set password", "Lock a PDF with a password", Icons.Rounded.Lock, PdfTool.Protect, onTool)
                    toolRow("Remove password", "Save an unlocked copy", Icons.Rounded.LockOpen, PdfTool.Unprotect, onTool)
                    toolRow("Combine", "Join PDFs into one", Icons.AutoMirrored.Rounded.MergeType, PdfTool.Combine, onTool)
                    toolRow("Split", "One file per page", Icons.AutoMirrored.Rounded.CallSplit, PdfTool.Split, onTool)
                    toolRow("Watermark", "Stamp text over the pages", Icons.AutoMirrored.Rounded.BrandingWatermark, PdfTool.Watermark, onTool)
                    toolRow("Flatten", "Bake forms and comments into the page", Icons.Rounded.Layers, PdfTool.Flatten, onTool)
                }
            }
            item {
                Text(
                    "Results are saved in ${PdfToolRunner.outputDir(context).absolutePath}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun toolRow(title: String, summary: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tool: PdfTool, onTool: (PdfTool) -> Unit) {
    SettingsRow(title, summary, icon, onClick = { onTool(tool) }) { Chevron() }
}

@Composable
private fun Chevron() = Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
