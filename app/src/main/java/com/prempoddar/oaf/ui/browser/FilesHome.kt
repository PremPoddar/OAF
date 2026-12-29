package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.tap
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.WifiTethering
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.PictureAsPdf
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.files.FtpShare
import com.prempoddar.oaf.format.FileKind
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.OutlinedBigButton
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.familyColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where the home screen can send the user. */
sealed interface HomeTarget {
    /** A folder; [focus] is a file in it to scroll to and point out. */
    data class Folder(val dir: File, val search: Boolean = false, val focus: String? = null) : HomeTarget
    data class Of(val category: Category) : HomeTarget
    data object Apps : HomeTarget
    data object Bin : HomeTarget
    data object Storage : HomeTarget
    data object Settings : HomeTarget
    data object Network : HomeTarget
    data object Share : HomeTarget
    data object Recents : HomeTarget
    data object Batch : HomeTarget
    /** All the PDF tools on one screen. */
    data object PdfTools : HomeTarget
    /** One of the PDF tools, on a file the user picks. */
    data class PdfToolTarget(val tool: com.prempoddar.oaf.pdf.PdfTool) : HomeTarget
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilesHome(onOpen: (DocSource) -> Unit, onGo: (HomeTarget) -> Unit) {
    val context = LocalContext.current
    val settings by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    val share by FtpShare.state.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(Storage.hasAllFilesAccess()) }
    LifecycleResumeEffect(Unit) { access = Storage.hasAllFilesAccess(); onPauseOrDispose { } }
    val legacyAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = Storage.hasAllFilesAccess() }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // Take a copy while the picker's permission is fresh; providers like Downloads do not
        // always let the viewer read their URIs later. See DocSource.received.
        scope.launch { onOpen(withContext(Dispatchers.IO) { DocSource.received(context, uri, null) }) }
    }
    val roots = remember(access) { Storage.roots(context) }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    fun openRecent(uri: String) {
        val u = Uri.parse(uri)
        onOpen(if (u.scheme == "file") DocSource.fromFile(File(u.path!!)) else DocSource.fromUri(context, u))
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding() + 24.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.browser_files_title), style = MaterialTheme.typography.displaySmall)
                        Text(stringResource(R.string.browser_open_any_file), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalIconButton(onClick = tap { onGo(HomeTarget.Settings) }) { Icon(Icons.Rounded.Settings, stringResource(R.string.common_settings)) }
                }
            }
            if (share.running) item {
                Surface(
                    onClick = { onGo(HomeTarget.Share) },
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WifiTethering, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(stringResource(R.string.browser_sharing_on), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.browser_sharing_on_subtitle), style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                    }
                }
            }
            item {
                // Looks like a search box; opens a search across the whole phone.
                Surface(
                    onClick = { if (access) onGo(HomeTarget.Folder(roots.first().dir, search = true)) else pick.launch(arrayOf("*/*")) },
                    shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(56.dp),
                ) {
                    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(14.dp))
                        Text(if (access) stringResource(R.string.browser_search_files_phone) else stringResource(R.string.browser_open_a_file), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            if (!access) {
                item {
                    NoAccess(
                        onAllow = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null)))
                                }.onFailure { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                            } else {
                                legacyAsk.launch(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
                            }
                        },
                        onPick = { pick.launch(arrayOf("*/*")) },
                    )
                }
            } else {
                items(roots, key = { "root" + it.dir.path }) { r -> StorageCard(r, primary = r == roots.first()) { onGo(HomeTarget.Folder(r.dir)) } }
                item { Label(stringResource(R.string.browser_categories_label)) }
                item { Categories(onGo) }
            }

            if (settings.recents.isNotEmpty()) {
                item { Label(stringResource(R.string.browser_recent_label)) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(settings.recents.take(20), key = { it.uri }) { r ->
                            val kind = runCatching { FileKind.valueOf(r.kind) }.getOrDefault(FileKind.UNKNOWN)
                            val file = Uri.parse(r.uri).takeIf { it.scheme == "file" }?.path?.let(::File)
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                Column(
                                    Modifier.width(136.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)
                                        .combinedClickable(onClick = { openRecent(r.uri) }, onLongClick = { Haptics.select(); menu = true }).padding(12.dp),
                                ) {
                                    KindMark(kind, file, 48.dp)
                                    FileNameText(r.name, MaterialTheme.typography.bodyMedium, Modifier.padding(top = 10.dp))
                                }
                                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    if (file?.parentFile != null && access) DropdownMenuItem(
                                        text = { Text(stringResource(R.string.browser_show_in_folder)) }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                                        onClick = tap { menu = false; onGo(HomeTarget.Folder(file.parentFile!!, focus = file.name)) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.browser_remove_from_recents)) }, leadingIcon = { Icon(Icons.Rounded.Close, null) },
                                        onClick = tap { menu = false; scope.launch { AppGraph.prefs.update { st -> st.copy(recents = st.recents.filter { it.uri != r.uri }) } } },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { onGo(HomeTarget.Recents) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.browser_see_all_recent), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            if (access && settings.favourites.isNotEmpty()) {
                item {
                    SettingsGroup(stringResource(R.string.browser_favourites_label)) {
                        settings.favourites.forEach { path ->
                            SettingsRow(File(path).name.ifEmpty { path }, File(path).parent, Icons.Rounded.Star, onClick = { onGo(HomeTarget.Folder(File(path))) }) { Chevron() }
                        }
                    }
                }
            }
            if (access) item {
                SettingsGroup(stringResource(R.string.browser_collections_label)) {
                    Storage.quickFolders().forEach { q ->
                        SettingsRow(q.labelRes?.let { stringResource(it) } ?: q.label, null, if (q.label == "Download") Icons.Rounded.Download else Icons.Rounded.Folder, onClick = { onGo(HomeTarget.Folder(q.dir)) }) { Chevron() }
                    }
                }
            }
            item {
                SettingsGroup(stringResource(R.string.browser_tools_label)) {
                    SettingsRow(stringResource(R.string.browser_pdf_tools), stringResource(R.string.browser_pdf_tools_subtitle), Icons.Rounded.PictureAsPdf, onClick = { onGo(HomeTarget.PdfTools) }) { Chevron() }
                    SettingsRow(stringResource(R.string.browser_batch_pictures), stringResource(R.string.browser_batch_pictures_subtitle), Icons.Rounded.Collections, onClick = { onGo(HomeTarget.Batch) }) { Chevron() }
                    SettingsRow(stringResource(R.string.browser_network_title), stringResource(R.string.browser_network_subtitle), Icons.Rounded.Lan, onClick = { onGo(HomeTarget.Network) }) { Chevron() }
                    SettingsRow(stringResource(R.string.browser_share_wifi), stringResource(R.string.browser_share_wifi_subtitle), Icons.Rounded.WifiTethering, onClick = { onGo(HomeTarget.Share) }) { Chevron() }
                    SettingsRow(stringResource(R.string.browser_apps_title), stringResource(R.string.browser_apps_subtitle), Icons.Rounded.Apps, onClick = { onGo(HomeTarget.Apps) }) { Chevron() }
                    if (access) SettingsRow(stringResource(R.string.browser_storage_title), stringResource(R.string.browser_storage_subtitle), Icons.Rounded.PieChart, onClick = { onGo(HomeTarget.Storage) }) { Chevron() }
                    SettingsRow(stringResource(R.string.browser_bin_title), stringResource(R.string.browser_bin_subtitle), Icons.Rounded.DeleteOutline, onClick = { onGo(HomeTarget.Bin) }) { Chevron() }
                }
            }
        }
    }
}

@Composable
private fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Label(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
)

@Composable
private fun StorageCard(root: Root, primary: Boolean, onClick: () -> Unit) {
    val space by produceState<Pair<Long, Long>?>(null, root.dir.path) {
        value = withContext(Dispatchers.IO) { root.dir.totalSpace to root.dir.usableSpace }
    }
    val total = space?.first ?: 0L
    val free = space?.second ?: 0L
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.extraLarge,
        color = if (primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (primary) Icons.Rounded.Smartphone else Icons.Rounded.SdStorage, null)
                Spacer(Modifier.width(12.dp))
                Text(root.labelRes?.let { stringResource(it) } ?: root.label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { ((total - free).toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(10.dp).clip(CircleShape),
                    color = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    trackColor = (if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface).copy(alpha = 0.12f),
                    drawStopIndicator = {},
                )
                Text(stringResource(R.string.browser_storage_used_free, humanSize(total - free), humanSize(free)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun Categories(onGo: (HomeTarget) -> Unit) {
    val paper = LocalPaper.current
    val items: List<Triple<Int, ImageVector, Pair<Color, HomeTarget>>> = listOf(
        Triple(Category.IMAGES.labelRes, categoryIcon(Category.IMAGES), familyColor(FileKind.IMAGE, paper.dark) to HomeTarget.Of(Category.IMAGES)),
        Triple(Category.VIDEOS.labelRes, categoryIcon(Category.VIDEOS), familyColor(FileKind.VIDEO, paper.dark) to HomeTarget.Of(Category.VIDEOS)),
        Triple(Category.AUDIO.labelRes, categoryIcon(Category.AUDIO), (if (paper.dark) Color(0xFF8CCBC3) else Color(0xFF1F7A70)) to HomeTarget.Of(Category.AUDIO)),
        Triple(Category.DOCUMENTS.labelRes, categoryIcon(Category.DOCUMENTS), familyColor(FileKind.PDF, paper.dark) to HomeTarget.Of(Category.DOCUMENTS)),
        Triple(Category.ARCHIVES.labelRes, categoryIcon(Category.ARCHIVES), familyColor(FileKind.ZIP, paper.dark) to HomeTarget.Of(Category.ARCHIVES)),
        Triple(Category.APKS.labelRes, categoryIcon(Category.APKS), familyColor(FileKind.XLSX, paper.dark) to HomeTarget.Of(Category.APKS)),
        Triple(R.string.browser_quick_download, Icons.Rounded.FolderOpen, MaterialTheme.colorScheme.primary to (Storage.quickFolders().firstOrNull { it.label == "Download" }?.let { HomeTarget.Folder(it.dir) } ?: HomeTarget.Folder(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)))),
    )
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (label, icon, rest) ->
                    val (color, target) = rest
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable { onGo(target) }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.large).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                            Icon(icon, null, tint = color, modifier = Modifier.size(28.dp))
                        }
                        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun NoAccess(onAllow: () -> Unit, onPick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Text(stringResource(R.string.browser_no_access_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.browser_no_access_body),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BigButton(stringResource(R.string.browser_allow_access), onAllow, Modifier.fillMaxWidth())
            OutlinedBigButton(stringResource(R.string.browser_pick_file_instead), onPick, Modifier.fillMaxWidth())
        }
    }
}
