package com.prempoddar.oaf.ui.pdf

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R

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
        if (uri == null) Toast.makeText(context, R.string.pdf_scanner_unavailable, Toast.LENGTH_LONG).show()
        else onOpen(DocSource.fromUri(context, uri, "application/pdf"))
    }
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File.createTempFile("pictures", ".pdf", context.cacheDir)
                    com.prempoddar.oaf.pdf.ImagesToPdf.make(context, uris, tmp)
                    com.prempoddar.oaf.scan.Scanner.keep(context, Uri.fromFile(tmp), context.getString(R.string.pdf_pictures_name)).also { tmp.delete() }
                }.getOrNull()
            }
            if (saved == null) Toast.makeText(context, R.string.pdf_make_failed, Toast.LENGTH_LONG).show()
            else onOpen(DocSource.fromUri(context, saved, "application/pdf"))
        }
    }
    ExpressiveScaffold(stringResource(R.string.pdf_tools_title), onBack = onBack) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsGroup(stringResource(R.string.pdf_make_group)) {
                    SettingsRow(stringResource(R.string.pdf_scan_to_pdf), stringResource(R.string.pdf_scan_summary), Icons.Rounded.DocumentScanner, onClick = scan) { Chevron() }
                    SettingsRow(
                        stringResource(R.string.pdf_pictures_to_pdf), stringResource(R.string.pdf_pictures_summary), Icons.Rounded.PictureAsPdf,
                        onClick = { pictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    ) { Chevron() }
                }
            }
            item {
                SettingsGroup(stringResource(R.string.pdf_change_group)) {
                    toolRow(stringResource(R.string.pdf_tool_compress), stringResource(R.string.pdf_tool_compress_summary), Icons.Rounded.Compress, PdfTool.Compress, onTool)
                    toolRow(stringResource(R.string.pdf_tool_set_password), stringResource(R.string.pdf_tool_set_password_summary), Icons.Rounded.Lock, PdfTool.Protect, onTool)
                    toolRow(stringResource(R.string.pdf_tool_remove_password), stringResource(R.string.pdf_tool_remove_password_summary), Icons.Rounded.LockOpen, PdfTool.Unprotect, onTool)
                    toolRow(stringResource(R.string.pdf_tool_combine), stringResource(R.string.pdf_tool_combine_summary), Icons.AutoMirrored.Rounded.MergeType, PdfTool.Combine, onTool)
                    toolRow(stringResource(R.string.pdf_tool_split), stringResource(R.string.pdf_tool_split_summary), Icons.AutoMirrored.Rounded.CallSplit, PdfTool.Split, onTool)
                    toolRow(stringResource(R.string.pdf_tool_watermark), stringResource(R.string.pdf_tool_watermark_summary), Icons.AutoMirrored.Rounded.BrandingWatermark, PdfTool.Watermark, onTool)
                    toolRow(stringResource(R.string.pdf_tool_flatten), stringResource(R.string.pdf_tool_flatten_summary), Icons.Rounded.Layers, PdfTool.Flatten, onTool)
                }
            }
            item {
                Text(
                    stringResource(R.string.pdf_results_saved_in, PdfToolRunner.outputDir(context).absolutePath),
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
private fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
