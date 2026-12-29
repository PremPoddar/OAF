package com.prempoddar.oaf.ui.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PieChart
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.AppLanguage
import com.prempoddar.oaf.data.AppLocale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.data.SortBy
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
private class SettingHit(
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
    onAbout: () -> Unit, onBin: () -> Unit, onStorage: () -> Unit, onCheckUpdates: () -> Unit,
    checking: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    var query by rememberSaveable { mutableStateOf("") }
    val update: ((OafSettings) -> OafSettings) -> Unit = { f -> scope.launch { AppGraph.prefs.update(f) } }
    // Stores update their own apps, so OAF doesn't offer to do it for them.
    val selfUpdate = remember { !Updater.managedByStore(context) }
    var languageDialog by rememberSaveable { mutableStateOf(false) }
    // AppLocale is the one store for the language: it wraps contexts, so the settings
    // screen reads the choice from there too (recreated with the activity on a change).
    val language = remember { AppLocale.get(context) }
    fun chooseLanguage(lang: AppLanguage) {
        languageDialog = false
        if (lang == language) return
        AppLocale.set(context, lang)
        context.findActivity()?.recreate()
    }
    val languageSummary = when (language) {
        AppLanguage.SYSTEM -> stringResource(R.string.settings_language_system)
        AppLanguage.ENGLISH -> "English"
        AppLanguage.PERSIAN -> "فارسی"
    }
    val sortSummary = when (s.sort) {
        SortBy.NAME -> stringResource(R.string.common_name)
        SortBy.DATE -> stringResource(R.string.settings_sort_newest)
        SortBy.SIZE -> stringResource(R.string.settings_sort_largest)
        SortBy.TYPE -> stringResource(R.string.common_type)
    }
    val q = query.trim()
    val hits = if (q.isEmpty()) emptyList() else settingsHits(context, s, language, update, onAppearance, onThumbnails, onAbout, onBin, onStorage, selfUpdate, onCheckUpdates) { languageDialog = true }.filter { hit ->
        val text = "${hit.title} ${hit.summary.orEmpty()} ${hit.keywords}".lowercase()
        q.lowercase().split(' ').filter { it.isNotBlank() }.all { text.contains(it) }
    }

    ExpressiveScaffold(stringResource(R.string.common_settings), onBack = onBack) { pad ->
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 32.dp)) {
            item {
                PillTextField(
                    value = query, onValueChange = { query = it }, label = stringResource(R.string.settings_search_hint),
                    leading = Icons.Rounded.Search, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (q.isNotEmpty()) {
                item {
                    SettingsGroup(if (hits.isEmpty()) null else stringResource(R.string.settings_results)) {
                        if (hits.isEmpty()) SettingsRow(stringResource(R.string.settings_no_results), stringResource(R.string.settings_no_results_summary, q), Icons.Rounded.Search)
                        else hits.forEach { hit ->
                            val toggle = hit.onToggle
                            if (hit.checked != null && toggle != null) {
                                SwitchRow(hit.title, hit.summary, hit.icon, hit.checked, hit.enabled, toggle)
                            } else {
                                SettingsRow(hit.title, hit.summary, hit.icon, hit.enabled, hit.onClick) { Chevron() }
                            }
                        }
                    }
                }
            } else {
                item {
                    SettingsGroup(stringResource(R.string.settings_look)) {
                        SettingsRow(stringResource(R.string.settings_appearance), stringResource(R.string.settings_appearance_summary), Icons.Rounded.Palette, onClick = onAppearance) { Chevron() }
                        SettingsRow(stringResource(R.string.settings_language), languageSummary, Icons.Rounded.Language, onClick = { languageDialog = true }) { Chevron() }
                        SwitchRow(stringResource(R.string.settings_grid_view), stringResource(R.string.settings_grid_view_summary), Icons.Rounded.GridView, s.grid) { v -> update { it.copy(grid = v) } }
                        SwitchRow(stringResource(R.string.settings_keep_screen_on), stringResource(R.string.settings_keep_screen_on_summary), Icons.Rounded.LightMode, s.keepScreenOn) { v -> update { it.copy(keepScreenOn = v) } }
                    }
                }
                item {
                    SettingsGroup(stringResource(R.string.settings_files)) {
                        SettingsRow(stringResource(R.string.settings_thumbnails), stringResource(R.string.settings_thumbnails_summary), Icons.Rounded.Image, onClick = onThumbnails) { Chevron() }
                        SwitchRow(stringResource(R.string.settings_show_hidden), stringResource(R.string.settings_show_hidden_summary), Icons.Rounded.VisibilityOff, s.showHidden) { v -> update { it.copy(showHidden = v) } }
                        SwitchRow(stringResource(R.string.settings_folders_first), null, Icons.Rounded.CreateNewFolder, s.foldersFirst) { v -> update { it.copy(foldersFirst = v) } }
                        SettingsRow(
                            stringResource(R.string.settings_sort_by), sortSummary,
                            Icons.AutoMirrored.Rounded.Sort,
                            onClick = { update { it.copy(sort = SortBy.entries[(s.sort.ordinal + 1) % SortBy.entries.size]) } },
                        )
                        SwitchRow(stringResource(R.string.settings_ask_before_deleting), stringResource(R.string.settings_ask_before_deleting_summary), Icons.Rounded.DeleteOutline, s.confirmDelete) { v -> update { it.copy(confirmDelete = v) } }
                        SettingsRow(stringResource(R.string.settings_clear_recent_files), stringResource(R.string.settings_remembered, s.recents.size), Icons.Rounded.History, enabled = s.recents.isNotEmpty(), onClick = { update { it.copy(recents = emptyList()) } })
                        SettingsRow(stringResource(R.string.settings_clear_recent_searches), stringResource(R.string.settings_remembered, s.recentSearches.size), Icons.Rounded.Search, enabled = s.recentSearches.isNotEmpty(), onClick = { update { it.copy(recentSearches = emptyList()) } })
                    }
                }
                item {
                    SettingsGroup(stringResource(R.string.settings_tools)) {
                        SettingsRow(stringResource(R.string.settings_bin), stringResource(R.string.settings_bin_summary), Icons.Rounded.DeleteOutline, onClick = onBin) { Chevron() }
                        SettingsRow(stringResource(R.string.settings_storage), stringResource(R.string.settings_storage_summary), Icons.Rounded.PieChart, onClick = onStorage) { Chevron() }
                    }
                }
                if (selfUpdate) item {
                    SettingsGroup(stringResource(R.string.settings_updates)) {
                        SettingsRow(
                            stringResource(R.string.settings_check_updates),
                            if (checking) stringResource(R.string.settings_checking) else stringResource(R.string.settings_version, Updater.installedName(context)),
                            Icons.Rounded.SystemUpdate, enabled = !checking, onClick = onCheckUpdates,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_check_automatically), stringResource(R.string.settings_check_automatically_summary),
                            Icons.Rounded.Autorenew, s.autoUpdate,
                        ) { v -> update { it.copy(autoUpdate = v) } }
                    }
                }
                item {
                    SettingsGroup(stringResource(R.string.settings_about)) {
                        SettingsRow(stringResource(R.string.settings_about_oaf), stringResource(R.string.settings_about_oaf_summary), Icons.Rounded.Info, onClick = onAbout) { Chevron() }
                    }
                }
            }
        }
    }
    if (languageDialog) {
        AlertDialog(
            onDismissRequest = { languageDialog = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column {
                    AppLanguage.entries.forEach { lang ->
                        Row(
                            Modifier.fillMaxWidth().clickable { chooseLanguage(lang) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = lang == language, onClick = { chooseLanguage(lang) })
                            Text(
                                when (lang) {
                                    AppLanguage.SYSTEM -> stringResource(R.string.settings_language_system)
                                    AppLanguage.ENGLISH -> "English"
                                    AppLanguage.PERSIAN -> "فارسی"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { languageDialog = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** Every setting the search can find, from this screen and from Appearance. */
private fun settingsHits(
    context: android.content.Context,
    s: OafSettings,
    language: AppLanguage,
    update: ((OafSettings) -> OafSettings) -> Unit,
    onAppearance: () -> Unit,
    onThumbnails: () -> Unit,
    onAbout: () -> Unit,
    onBin: () -> Unit,
    onStorage: () -> Unit,
    selfUpdate: Boolean,
    onCheckUpdates: () -> Unit,
    onLanguage: () -> Unit,
): List<SettingHit> = buildList {
    fun str(id: Int) = context.getString(id)
    add(SettingHit(str(R.string.settings_appearance), str(R.string.settings_appearance_summary), Icons.Rounded.Palette, "dark mode night color colour theme font shape haptic", onClick = onAppearance))
    add(
        SettingHit(
            str(R.string.settings_language),
            when (language) {
                AppLanguage.SYSTEM -> str(R.string.settings_language_system)
                AppLanguage.ENGLISH -> "English"
                AppLanguage.PERSIAN -> "فارسی"
            },
            Icons.Rounded.Language, "language locale english persian farsi", onClick = onLanguage,
        ),
    )
    add(SettingHit(str(R.string.settings_grid_view), str(R.string.settings_grid_view_summary), Icons.Rounded.GridView, "layout tiles", checked = s.grid, onToggle = { v -> update { it.copy(grid = v) } }))
    add(SettingHit(str(R.string.settings_keep_screen_on), str(R.string.settings_keep_screen_on_summary), Icons.Rounded.LightMode, "awake sleep dim timeout reading viewer", checked = s.keepScreenOn, onToggle = { v -> update { it.copy(keepScreenOn = v) } }))
    add(SettingHit(str(R.string.settings_thumbnails), str(R.string.settings_thumbnails_summary), Icons.Rounded.Image, "pictures videos pdf documents sheets slides books text fonts preview", onClick = onThumbnails))
    add(SettingHit(str(R.string.settings_show_hidden), str(R.string.settings_show_hidden_summary), Icons.Rounded.VisibilityOff, "dot files", checked = s.showHidden, onToggle = { v -> update { it.copy(showHidden = v) } }))
    add(SettingHit(str(R.string.settings_folders_first), str(R.string.settings_folders_first_summary), Icons.Rounded.CreateNewFolder, "order sorting", checked = s.foldersFirst, onToggle = { v -> update { it.copy(foldersFirst = v) } }))
    add(
        SettingHit(
            str(R.string.settings_sort_by),
            when (s.sort) {
                SortBy.NAME -> str(R.string.common_name)
                SortBy.DATE -> str(R.string.settings_sort_newest)
                SortBy.SIZE -> str(R.string.settings_sort_largest)
                SortBy.TYPE -> str(R.string.common_type)
            },
            Icons.AutoMirrored.Rounded.Sort, "order name date size type newest largest",
            onClick = { update { it.copy(sort = SortBy.entries[(s.sort.ordinal + 1) % SortBy.entries.size]) } },
        ),
    )
    add(SettingHit(str(R.string.settings_ask_before_deleting), str(R.string.settings_ask_before_deleting_summary), Icons.Rounded.DeleteOutline, "confirm bin trash", checked = s.confirmDelete, onToggle = { v -> update { it.copy(confirmDelete = v) } }))
    add(SettingHit(str(R.string.settings_clear_recent_files), context.getString(R.string.settings_remembered, s.recents.size), Icons.Rounded.History, "history", enabled = s.recents.isNotEmpty(), onClick = { update { it.copy(recents = emptyList()) } }))
    add(SettingHit(str(R.string.settings_clear_recent_searches), context.getString(R.string.settings_remembered, s.recentSearches.size), Icons.Rounded.Search, "history queries", enabled = s.recentSearches.isNotEmpty(), onClick = { update { it.copy(recentSearches = emptyList()) } }))
    add(SettingHit(str(R.string.settings_bin), str(R.string.settings_bin_summary), Icons.Rounded.DeleteOutline, "trash deleted", onClick = onBin))
    add(SettingHit(str(R.string.settings_storage), str(R.string.settings_storage_summary), Icons.Rounded.PieChart, "space size", onClick = onStorage))
    if (selfUpdate) {
        add(SettingHit(str(R.string.settings_check_updates), str(R.string.settings_check_updates_summary), Icons.Rounded.SystemUpdate, "upgrade version new release", onClick = onCheckUpdates))
        add(SettingHit(str(R.string.settings_check_updates_auto_title), str(R.string.settings_check_automatically_summary), Icons.Rounded.Autorenew, "daily automatic upgrade", checked = s.autoUpdate, onToggle = { v -> update { it.copy(autoUpdate = v) } }))
    }
    add(SettingHit(str(R.string.settings_about_oaf), str(R.string.settings_about_oaf_summary), Icons.Rounded.Info, "version credits licence", onClick = onAbout))

    add(SettingHit(str(R.string.settings_theme), str(R.string.settings_theme_summary), Icons.Rounded.Wallpaper, "dark mode night auto oled", onClick = onAppearance))
    add(SettingHit(str(R.string.settings_accent_colour), str(R.string.settings_accent_colour_summary), Icons.Rounded.Palette, "color theme", onClick = onAppearance))
    add(SettingHit(str(R.string.settings_colour_style), str(R.string.settings_colour_style_summary), Icons.Rounded.Contrast, "palette faithful calm vibrant playful monochrome", onClick = onAppearance))
    add(
        SettingHit(
            str(R.string.design_material_you),
            if (dynamicColourSupported) str(R.string.design_material_you_summary) else str(R.string.design_needs_android_12),
            Icons.Rounded.Wallpaper, "dynamic wallpaper android 12", checked = s.appearance.dynamic && dynamicColourSupported,
            enabled = dynamicColourSupported, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(dynamic = v)) } },
        ),
    )
    add(SettingHit(str(R.string.design_font), str(s.appearance.font.labelRes), Icons.Rounded.TextFields, "typeface", onClick = onAppearance))
    add(SettingHit(str(R.string.design_text_size), str(s.appearance.textSize.labelRes), Icons.Rounded.FormatSize, "font scale bigger smaller", onClick = onAppearance))
    add(SettingHit(str(R.string.design_contrast), str(s.appearance.contrast.labelRes), Icons.Rounded.Contrast, "accessibility", onClick = onAppearance))
    add(SettingHit(str(R.string.design_shapes), str(s.appearance.corners.labelRes), Icons.Rounded.RoundedCorner, "corners rounded sharp pill", onClick = onAppearance))
    add(SettingHit(str(R.string.design_haptic_feedback), str(R.string.design_haptic_feedback_summary), Icons.Rounded.TouchApp, "vibration buzz", checked = s.appearance.haptics, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(haptics = v)) } }))
    add(SettingHit(str(R.string.design_scroll_long_names), str(R.string.design_scroll_long_names_summary), Icons.Rounded.SwapHoriz, "marquee filenames", checked = s.appearance.scrollNames, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(scrollNames = v)) } }))
    add(SettingHit(str(R.string.design_compact), str(R.string.design_compact_summary), Icons.Rounded.UnfoldLess, "density small", checked = s.appearance.compact, onToggle = { v -> update { it.copy(appearance = it.appearance.copy(compact = v)) } }))
    add(SettingHit(str(R.string.design_reset_appearance), str(R.string.design_reset_appearance_summary), Icons.Rounded.Palette, "default restore", onClick = onAppearance))
}

/** The preview switches that used to fill the main settings screen. */
@Composable
fun ThumbnailsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val s by AppGraph.prefs.settings.collectAsStateWithLifecycle(OafSettings())
    fun update(f: (OafSettings) -> OafSettings) = scope.launch { AppGraph.prefs.update(f) }

    ExpressiveScaffold(stringResource(R.string.settings_thumbnails), onBack = onBack) { pad ->
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 32.dp)) {
            item {
                SettingsGroup(stringResource(R.string.settings_previews)) {
                    SwitchRow(stringResource(R.string.settings_show_thumbnails), stringResource(R.string.settings_show_thumbnails_summary), Icons.Rounded.Image, s.thumbnails) { v -> update { it.copy(thumbnails = v) } }
                }
            }
            if (s.thumbnails) item {
                SettingsGroup(stringResource(R.string.settings_show_previews_for)) {
                    ThumbType.entries.forEach { t ->
                        SwitchRow(stringResource(t.labelRes), null, null, t !in s.thumbsOff) { v -> update { it.copy(thumbsOff = if (v) it.thumbsOff - t else it.thumbsOff + t) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** The activity behind any wrappers (the locale wrap, Compose's own), if there is one. */
private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
