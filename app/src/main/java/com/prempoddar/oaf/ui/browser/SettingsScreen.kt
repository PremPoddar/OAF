package com.prempoddar.oaf.ui.browser

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.data.SortBy
import com.prempoddar.oaf.data.restoredDefaults
import com.prempoddar.oaf.data.ThumbType
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.design.SwitchRow
import com.prempoddar.oaf.ui.design.dynamicColourSupported
import com.prempoddar.oaf.update.Updater
import kotlinx.coroutines.launch

/** One row that settings search can find. [checked] rows toggle in place; the rest open a screen. */
internal class SettingHit(
    val title: String,
    val summary: String?,
    val icon: ImageVector,
    val keywords: String = "",
    val checked: Boolean? = null,
    val enabled: Boolean = true,
    val onToggle: ((Boolean) -> Unit)? = null,
    val onClick: (() -> Unit)? = null,
)

@Composable
fun SettingsScreen(
    onBack: () -> Unit, onAppearance: () -> Unit, onThumbnails: () -> Unit,
    onAbout: () -> Unit, onCheckUpdates: () -> Unit,
    checking: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    var query by rememberSaveable { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    val update: ((OafSettings) -> OafSettings) -> Unit = { f -> scope.launch { AppGraph.prefs.update(f) } }
    // Stores update their own apps, so OAF doesn't offer to do it for them.
    val selfUpdate = remember { !Updater.managedByStore(context) }
    val q = query.trim()
    val hits = if (q.isEmpty()) emptyList() else settingsSearch(
        settingsHits(s, update, onAppearance, onThumbnails, onAbout, selfUpdate, onCheckUpdates) { confirmReset = true },
        q,
    )
    val listState = rememberLazyListState()
    var searchFocused by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // Keep the field and results above the keyboard when it opens.
    LaunchedEffect(searchFocused, imeVisible) {
        if (searchFocused && imeVisible) listState.animateScrollToItem(0)
    }

    ExpressiveScaffold("Settings", onBack = onBack) { pad ->
        LazyColumn(state = listState, modifier = Modifier.imePadding(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 32.dp)) {
            item {
                PillTextField(
                    value = query, onValueChange = { query = it }, label = "Search settings",
                    leading = Icons.Rounded.Search,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).onFocusChanged { searchFocused = it.isFocused },
                )
            }
            if (q.isNotEmpty()) {
                item {
                    if (hits.isEmpty()) {
                        SettingsGroup(modifier = Modifier.padding(top = 12.dp)) {
                            SettingsRow("No settings found", "Nothing matches \"$q\"", Icons.Rounded.Search)
                        }
                    } else {
                        SettingsGroup("Results") {
                            hits.forEach { hit ->
                                val toggle = hit.onToggle
                                if (hit.checked != null && toggle != null) {
                                    SwitchRow(hit.title, hit.summary, hit.icon, hit.checked, hit.enabled, toggle)
                                } else {
                                    SettingsRow(hit.title, hit.summary, hit.icon, hit.enabled, hit.onClick) { Chevron() }
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    SettingsGroup("Look") {
                        SettingsRow("Appearance", "Theme, colours, font, shapes and haptics", Icons.Rounded.Palette, onClick = onAppearance) { Chevron() }
                        SwitchRow("Grid view", "Big previews instead of a list", Icons.Rounded.GridView, s.grid) { v -> update { it.copy(grid = v) } }
                        SwitchRow("Keep screen on", "While a document is open", Icons.Rounded.LightMode, s.keepScreenOn) { v -> update { it.copy(keepScreenOn = v) } }
                    }
                }
                item {
                    SettingsGroup("Files") {
                        SettingsRow("Thumbnails", "Choose which file previews appear", Icons.Rounded.Image, onClick = onThumbnails) { Chevron() }
                        SwitchRow("Show hidden files", "Names that start with a dot", Icons.Rounded.VisibilityOff, s.showHidden) { v -> update { it.copy(showHidden = v) } }
                        SwitchRow("Folders first", null, Icons.Rounded.CreateNewFolder, s.foldersFirst) { v -> update { it.copy(foldersFirst = v) } }
                        SettingsRow(
                            "Sort by", when (s.sort) { SortBy.NAME -> "Name"; SortBy.DATE -> "Newest first"; SortBy.SIZE -> "Largest first"; SortBy.TYPE -> "Type" },
                            Icons.AutoMirrored.Rounded.Sort,
                            onClick = { update { it.copy(sort = SortBy.entries[(s.sort.ordinal + 1) % SortBy.entries.size]) } },
                        )
                        SwitchRow("Ask before deleting", "Choose bin or forever each time. Off: straight to the bin", Icons.Rounded.DeleteOutline, s.confirmDelete) { v -> update { it.copy(confirmDelete = v) } }
                        SettingsRow("Clear recent files", "${s.recents.size} remembered", Icons.Rounded.History, enabled = s.recents.isNotEmpty(), onClick = { update { it.copy(recents = emptyList()) } })
                        SettingsRow("Clear recent searches", "${s.recentSearches.size} remembered", Icons.Rounded.Search, enabled = s.recentSearches.isNotEmpty(), onClick = { update { it.copy(recentSearches = emptyList()) } })
                    }
                }
                if (selfUpdate) item {
                    SettingsGroup("Updates") {
                        SettingsRow(
                            "Check for updates", if (checking) "Checking" else "Version ${Updater.installedName(context)}",
                            Icons.Rounded.SystemUpdate, enabled = !checking, onClick = onCheckUpdates,
                        )
                        SwitchRow(
                            "Check automatically", "Once a day, from this website",
                            Icons.Rounded.Autorenew, s.autoUpdate,
                        ) { v -> update { it.copy(autoUpdate = v) } }
                    }
                }
                item {
                    SettingsGroup("Defaults") {
                        SettingsRow("Restore defaults", "Reset appearance, layout and other settings", Icons.Rounded.RestartAlt, onClick = { confirmReset = true })
                    }
                }
                item {
                    SettingsGroup("About") {
                        SettingsRow("About OAF", "Version, licences", Icons.Rounded.Info, onClick = onAbout) { Chevron() }
                    }
                }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Restore defaults?") },
            text = { Text("Appearance, layout, sorting and other settings go back to how they started. Your files, favourites and recent list stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    update { it.restoredDefaults() }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/** Every setting the search can find, from this screen and from Appearance. */
internal fun settingsSearch(hits: List<SettingHit>, query: String): List<SettingHit> {
    val words = query.trim().lowercase().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return hits.filter { hit ->
        val text = "${hit.title} ${hit.summary.orEmpty()} ${hit.keywords}".lowercase()
        words.all { text.contains(it) }
    }
}

internal fun settingsHits(
    s: OafSettings,
    update: ((OafSettings) -> OafSettings) -> Unit,
    onAppearance: () -> Unit,
    onThumbnails: () -> Unit,
    onAbout: () -> Unit,
    selfUpdate: Boolean,
    onCheckUpdates: () -> Unit,
    onRestoreDefaults: () -> Unit,
): List<SettingHit> = buildList {
    add(SettingHit("Appearance", "Theme, colours, font, shapes and haptics", Icons.Rounded.Palette, "dark mode night color colour theme font shape haptic spacing gap padding", onClick = onAppearance))
    add(SettingHit("Grid view", "Big previews instead of a list", Icons.Rounded.GridView, "grid layout tiles thumbnails photos compact", checked = s.grid, onToggle = { v -> update { it.copy(grid = v) } }))
    add(SettingHit("Spacing", "Space between files in a grid", Icons.Rounded.GridView, "gap spacing padding margin grid distance size slider", onClick = onAppearance))
    add(SettingHit("Keep screen on", "While a document is open", Icons.Rounded.LightMode, "screen awake sleep dim timeout reading viewer", checked = s.keepScreenOn, onToggle = { v -> update { it.copy(keepScreenOn = v) } }))
    add(SettingHit("Thumbnails", "Choose which file previews appear", Icons.Rounded.Image, "show thumbnails previews pictures videos pdf documents sheets slides books text fonts preview", onClick = onThumbnails))
    add(SettingHit("Show thumbnails", "Previews of what's inside files, instead of their type", Icons.Rounded.Image, "thumbnails previews pictures images icons", checked = s.thumbnails, onToggle = { v -> update { it.copy(thumbnails = v) } }))
    ThumbType.entries.forEach { type ->
        val extra = when (type) {
            ThumbType.PICTURES -> "photos photo images thumbnails previews"
            ThumbType.VIDEOS -> "videos video movies thumbnails previews"
            ThumbType.SONGS -> "songs music audio album covers thumbnails previews"
            ThumbType.APPS -> "apps apk applications icons thumbnails previews"
            ThumbType.PDF -> "pdf pdfs thumbnails previews"
            ThumbType.DOCUMENTS -> "word doc docx documents thumbnails previews"
            ThumbType.SHEETS -> "excel xlsx csv spreadsheets sheets thumbnails previews"
            ThumbType.SLIDES -> "powerpoint ppt pptx slides presentations thumbnails previews"
            ThumbType.BOOKS -> "epub books e-book covers thumbnails previews"
            ThumbType.TEXT -> "text code html markdown json thumbnails previews"
            ThumbType.FONTS -> "font fonts typeface ttf otf thumbnails previews"
        }
        add(
            SettingHit(
                type.label, null, Icons.Rounded.Image, "$extra thumbnails previews",
                checked = type !in s.thumbsOff,
                onToggle = { v -> update { it.copy(thumbsOff = if (v) it.thumbsOff - type else it.thumbsOff + type) } },
            ),
        )
    }
    add(SettingHit("Show hidden files", "Names that start with a dot", Icons.Rounded.VisibilityOff, "hidden dot files", checked = s.showHidden, onToggle = { v -> update { it.copy(showHidden = v) } }))
    add(SettingHit("Folders first", "Keep folders above files", Icons.Rounded.CreateNewFolder, "folders files order sorting", checked = s.foldersFirst, onToggle = { v -> update { it.copy(foldersFirst = v) } }))
    add(SettingHit("Sort by", when (s.sort) { SortBy.NAME -> "Name"; SortBy.DATE -> "Newest first"; SortBy.SIZE -> "Largest first"; SortBy.TYPE -> "Type" }, Icons.AutoMirrored.Rounded.Sort, "sort order name date size type newest largest", onClick = { update { it.copy(sort = SortBy.entries[(s.sort.ordinal + 1) % SortBy.entries.size]) } }))
    add(SettingHit("Ask before deleting", "Choose bin or forever each time. Off: straight to the bin", Icons.Rounded.DeleteOutline, "delete confirm bin trash", checked = s.confirmDelete, onToggle = { v -> update { it.copy(confirmDelete = v) } }))
    add(SettingHit("Clear recent files", "${s.recents.size} remembered", Icons.Rounded.History, "clear recent history", enabled = s.recents.isNotEmpty(), onClick = { update { it.copy(recents = emptyList()) } }))
    add(SettingHit("Clear recent searches", "${s.recentSearches.size} remembered", Icons.Rounded.Search, "clear history queries", enabled = s.recentSearches.isNotEmpty(), onClick = { update { it.copy(recentSearches = emptyList()) } }))
    if (selfUpdate) {
        add(SettingHit("Check for updates", "Look for a newer release", Icons.Rounded.SystemUpdate, "update upgrade version new release", onClick = onCheckUpdates))
        add(SettingHit("Check for updates automatically", "Once a day, from this website", Icons.Rounded.Autorenew, "auto update automatic daily upgrade", checked = s.autoUpdate, onToggle = { v -> update { it.copy(autoUpdate = v) } }))
    }
    add(SettingHit("Restore defaults", "Reset appearance, layout and other settings", Icons.Rounded.RestartAlt, "reset restore default factory settings", onClick = onRestoreDefaults))
    add(SettingHit("About OAF", "Version, licences", Icons.Rounded.Info, "about version credits licence license", onClick = onAbout))

    add(SettingHit("Theme", "Light, dark, OLED and more", Icons.Rounded.Wallpaper, "theme dark mode light night auto oled", onClick = onAppearance))
    add(SettingHit("Accent colour", "The colour of buttons and highlights", Icons.Rounded.Palette, "accent color colour theme", onClick = onAppearance))
    add(SettingHit("Colour style", "How colours are mixed from the accent", Icons.Rounded.Contrast, "colour style color palette faithful calm vibrant playful monochrome", onClick = onAppearance))
    add(
        SettingHit(
            "Material You", if (dynamicColourSupported) "Colours from your wallpaper" else "Needs Android 12 or newer",
            Icons.Rounded.Wallpaper, "material you dynamic wallpaper android 12", checked = s.appearance.dynamic && dynamicColourSupported,
            enabled = dynamicColourSupported, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(dynamic = v)) } },
        ),
    )
    add(SettingHit("Font", s.appearance.font.label, Icons.Rounded.TextFields, "font typeface fonts", onClick = onAppearance))
    add(SettingHit("Text size", s.appearance.textSize.label, Icons.Rounded.FormatSize, "text size font scale bigger smaller", onClick = onAppearance))
    add(SettingHit("Contrast", s.appearance.contrast.label, Icons.Rounded.Contrast, "contrast accessibility high", onClick = onAppearance))
    add(SettingHit("Shapes", s.appearance.corners.label, Icons.Rounded.RoundedCorner, "shapes corners rounded sharp pill", onClick = onAppearance))
    add(SettingHit("Haptic feedback", "Gentle taps on buttons, switches and sliders", Icons.Rounded.TouchApp, "haptic feedback vibration buzz", checked = s.appearance.haptics, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(haptics = v)) } }))
    add(SettingHit("Scroll long names", "Slide file names that don't fit instead of shortening them", Icons.Rounded.SwapHoriz, "scroll long names marquee filenames", checked = s.appearance.scrollNames, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(scrollNames = v)) } }))
    add(SettingHit("Compact", "Tighter spacing, more on screen", Icons.Rounded.UnfoldLess, "compact density small spacing", checked = s.appearance.compact, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(compact = v)) } }))
    add(SettingHit("Reset appearance", "The app's own colours, font and shapes", Icons.Rounded.Palette, "reset appearance default restore", onClick = onAppearance))
}

/** The preview switches that used to fill the main settings screen. */
@Composable
fun ThumbnailsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val s by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    fun update(f: (OafSettings) -> OafSettings) = scope.launch { AppGraph.prefs.update(f) }

    ExpressiveScaffold("Thumbnails", onBack = onBack) { pad ->
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 32.dp)) {
            item {
                SettingsGroup("Previews") {
                    SwitchRow("Show thumbnails", "Previews of what's inside files, instead of their type", Icons.Rounded.Image, s.thumbnails) { v -> update { it.copy(thumbnails = v) } }
                }
            }
            if (s.thumbnails) item {
                SettingsGroup("Show previews for") {
                    ThumbType.entries.forEach { t ->
                        SwitchRow(t.label, null, null, t !in s.thumbsOff) { v -> update { it.copy(thumbsOff = if (v) it.thumbsOff - t else it.thumbsOff + t) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Chevron() = Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
