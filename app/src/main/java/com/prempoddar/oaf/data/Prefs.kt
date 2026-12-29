package com.prempoddar.oaf.data

import androidx.annotation.StringRes
import com.prempoddar.oaf.R
import com.prempoddar.oaf.ui.design.Appearance
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

enum class SortBy { NAME, DATE, SIZE, TYPE }

/** The kinds of file whose previews can be turned off one by one. */
enum class ThumbType(val label: String, @StringRes val labelRes: Int) {
    PICTURES("Pictures", R.string.core_thumb_pictures), VIDEOS("Videos", R.string.core_thumb_videos),
    SONGS("Song covers", R.string.core_thumb_songs), APPS("App icons", R.string.core_thumb_apps),
    PDF("PDFs", R.string.core_thumb_pdfs), DOCUMENTS("Word documents", R.string.core_thumb_documents),
    SHEETS("Spreadsheets", R.string.core_thumb_sheets), SLIDES("Presentations", R.string.core_thumb_slides),
    BOOKS("E-book covers", R.string.core_thumb_books), TEXT("Text and code", R.string.core_thumb_text),
    FONTS("Fonts", R.string.core_thumb_fonts),
}

@Serializable
data class Recent(
    val uri: String,
    val name: String,
    val kind: String,
    val openedAt: Long,
    /** Where reading stopped: page, scroll offset or sheet — meaning depends on the viewer. */
    val position: Int = 0,
)

data class OafSettings(
    val appearance: Appearance = Appearance(),
    val sort: SortBy = SortBy.NAME,
    /** Z to A, newest, largest first. */
    val descending: Boolean = false,
    /** Light or dark pages in the viewers, whatever the rest of the app uses; SYSTEM follows the app. */
    val viewerMode: Appearance.Mode = Appearance.Mode.SYSTEM,
    /** Keep the screen awake while a document is open. */
    val keepScreenOn: Boolean = false,
    val showHidden: Boolean = false,
    val grid: Boolean = true,
    val foldersFirst: Boolean = true,
    /** Ask before moving to the bin. */
    val confirmDelete: Boolean = true,
    val recents: List<Recent> = emptyList(),
    /**
     * Sort order chosen in each place ("folders", "category:IMAGES"…), so photos can be newest
     * first while files stay by name. Places never sorted use [sort] and [descending].
     */
    val sorts: Map<String, Pair<SortBy, Boolean>> = emptyMap(),
    val favourites: List<String> = emptyList(),
    /** Previews of files' contents instead of type labels. */
    val thumbnails: Boolean = true,
    /** Types whose previews are turned off, even with [thumbnails] on. */
    val thumbsOff: Set<ThumbType> = emptySet(),
    /** Look for a newer release once a day. Only used when no app store manages the install. */
    val autoUpdate: Boolean = true,
    /** List or grid chosen in each folder, so one can show previews while another stays a list. */
    val grids: Map<String, Boolean> = emptyMap(),
    /** Light or dark pages chosen for each file, so one PDF can differ from the rest. */
    val viewerModes: Map<String, Appearance.Mode> = emptyMap(),
    /** Searches typed in the browser, newest first. */
    val recentSearches: List<String> = emptyList(),
    // The language lives in AppLocale alone, which is what wraps contexts.
)

// A corrupt settings file must not crash every launch: DataStore replaces an unreadable
// file with empty preferences (defaults) instead of throwing on every read.
private val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class Prefs(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val strings = ListSerializer(String.serializer())
    private val recentList = ListSerializer(Recent.serializer())
    private val boolMap = MapSerializer(String.serializer(), Boolean.serializer())
    private val stringMap = MapSerializer(String.serializer(), String.serializer())

    private object K {
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic")
        val accent = intPreferencesKey("accent")
        val black = booleanPreferencesKey("pure_black")
        val sorts = stringPreferencesKey("sorts")
        val look = stringPreferencesKey("look")
        val foldersFirst = booleanPreferencesKey("folders_first")
        val confirmDelete = booleanPreferencesKey("confirm_delete")
        val sort = stringPreferencesKey("sort")
        val descending = booleanPreferencesKey("descending")
        val viewerMode = stringPreferencesKey("viewer_mode")
        val hidden = booleanPreferencesKey("hidden")
        val grid = booleanPreferencesKey("grid")
        val recents = stringPreferencesKey("recents")
        val favourites = stringPreferencesKey("favourites")
        val thumbnails = booleanPreferencesKey("thumbnails")
        val thumbsOff = stringPreferencesKey("thumbs_off")
        val autoUpdate = booleanPreferencesKey("auto_update")
        val grids = stringPreferencesKey("folder_grids")
        val viewerModes = stringPreferencesKey("file_viewer_modes")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val recentSearches = stringPreferencesKey("recent_searches")
    }

    // Any other read failure (I/O error) also falls back to defaults rather than crashing.
    val settings: Flow<OafSettings> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }
    suspend fun current() = settings.first()

    suspend fun update(f: (OafSettings) -> OafSettings) {
        try {
            context.dataStore.edit { p ->
                val n = f(p.toSettings())
                p[K.theme] = n.appearance.mode.name
                p[K.dynamic] = n.appearance.dynamic
                p[K.black] = n.appearance.pureBlack
                p[K.look] = n.appearance.extras()
                n.appearance.accent?.let { p[K.accent] = it } ?: p.remove(K.accent)
                p[K.foldersFirst] = n.foldersFirst
                p[K.confirmDelete] = n.confirmDelete
                p[K.sort] = n.sort.name
                p[K.descending] = n.descending
                p[K.sorts] = SortMap.encode(n.sorts)
                p[K.viewerMode] = n.viewerMode.name
                p[K.hidden] = n.showHidden
                p[K.grid] = n.grid
                p[K.recents] = json.encodeToString(recentList, n.recents.take(MAX_RECENTS))
                p[K.favourites] = json.encodeToString(strings, n.favourites)
                p[K.thumbnails] = n.thumbnails
                p[K.thumbsOff] = n.thumbsOff.joinToString(",") { it.name }
                p[K.autoUpdate] = n.autoUpdate
                p[K.grids] = json.encodeToString(boolMap, n.grids)
                p[K.viewerModes] = json.encodeToString(stringMap, n.viewerModes.mapValues { it.value.name })
                p[K.keepScreenOn] = n.keepScreenOn
                p[K.recentSearches] = json.encodeToString(strings, n.recentSearches)
                }
        } catch (e: IOException) {
            // Settings could not be read or written; keep running on defaults / last values.
        }
    }

    suspend fun opened(uri: String, name: String, kind: String, now: Long = System.currentTimeMillis()) = update { s ->
        val old = s.recents.firstOrNull { it.uri == uri }
        s.copy(recents = listOf(Recent(uri, name, kind, now, old?.position ?: 0)) + s.recents.filter { it.uri != uri })
    }

    suspend fun position(uri: String): Int = current().recents.firstOrNull { it.uri == uri }?.position ?: 0

    suspend fun savePosition(uri: String, position: Int) = update { s ->
        s.copy(recents = s.recents.map { if (it.uri == uri) it.copy(position = position) else it })
    }

    /** A stored value, or null when absent or stored under a different type (which throws). */
    private fun <T> Preferences.safe(key: Preferences.Key<T>): T? = runCatching { this[key] }.getOrNull()

    private fun Preferences.toSettings(): OafSettings {
        val d = OafSettings()
        return OafSettings(
            appearance = Appearance(
                mode = safe(K.theme)?.let { runCatching { Appearance.Mode.valueOf(it) }.getOrNull() } ?: Appearance.Mode.SYSTEM,
                dynamic = safe(K.dynamic) ?: false,
                accent = safe(K.accent),
                pureBlack = safe(K.black) ?: false,
            ).withExtras(safe(K.look)),
            foldersFirst = safe(K.foldersFirst) ?: d.foldersFirst,
            confirmDelete = safe(K.confirmDelete) ?: d.confirmDelete,
            sort = safe(K.sort)?.let { runCatching { SortBy.valueOf(it) }.getOrNull() } ?: d.sort,
            // Before there was a direction, dates and sizes always listed the newest and largest first.
            descending = safe(K.descending) ?: (safe(K.sort) == SortBy.DATE.name || safe(K.sort) == SortBy.SIZE.name),
            sorts = SortMap.decode(safe(K.sorts)),
            viewerMode = safe(K.viewerMode)?.let { runCatching { Appearance.Mode.valueOf(it) }.getOrNull() } ?: d.viewerMode,
            showHidden = safe(K.hidden) ?: d.showHidden,
            grid = safe(K.grid) ?: d.grid,
            recents = safe(K.recents)?.let { runCatching { json.decodeFromString(recentList, it) }.getOrNull() } ?: d.recents,
            favourites = safe(K.favourites)?.let { runCatching { json.decodeFromString(strings, it) }.getOrNull() } ?: d.favourites,
            thumbnails = safe(K.thumbnails) ?: d.thumbnails,
            thumbsOff = safe(K.thumbsOff).orEmpty().split(',').mapNotNull { n -> ThumbType.entries.firstOrNull { it.name == n } }.toSet(),
            autoUpdate = safe(K.autoUpdate) ?: d.autoUpdate,
            grids = safe(K.grids)?.let { runCatching { json.decodeFromString(boolMap, it) }.getOrNull() } ?: d.grids,
            viewerModes = safe(K.viewerModes)?.let { runCatching { json.decodeFromString(stringMap, it) }.getOrNull() }
                ?.mapNotNull { (uri, name) -> Appearance.Mode.entries.firstOrNull { it.name == name }?.let { uri to it } }?.toMap() ?: d.viewerModes,
            keepScreenOn = safe(K.keepScreenOn) ?: d.keepScreenOn,
            recentSearches = safe(K.recentSearches)?.let { runCatching { json.decodeFromString(strings, it) }.getOrNull() } ?: d.recentSearches,
        )
    }

    companion object {
        const val MAX_RECENTS = 60
    }
}

/** The sort for [place]: its own if one was picked there, else the app-wide one. */
fun OafSettings.sortFor(place: String): Pair<SortBy, Boolean> = sorts[place] ?: (sort to descending)

/** These settings with [place] sorted by [by], [descending] or not. */
fun OafSettings.sortedAt(place: String, by: SortBy, descending: Boolean) = copy(sorts = sorts + (place to (by to descending)))

/** The layout for the folder at [path]: its own if one was picked there, else [fallback]. */
fun OafSettings.gridFor(path: String, fallback: Boolean = grid): Boolean = grids[path] ?: fallback

/** These settings with the folder at [path] shown as a grid or a list. */
fun OafSettings.gridAt(path: String, value: Boolean) = copy(grids = grids + (path to value))

/** The page theme for the file at [uri]: its own if one was picked there, else the viewer-wide one. */
fun OafSettings.viewerModeFor(uri: String): Appearance.Mode = viewerModes[uri] ?: viewerMode

/** These settings with the file at [uri]'s pages shown in [mode]. */
fun OafSettings.viewerModeAt(uri: String, mode: Appearance.Mode) = copy(viewerModes = viewerModes + (uri to mode))

/** "folders=NAME:0;category:IMAGES=DATE:1", as kept in the preferences. */
internal object SortMap {
    fun encode(m: Map<String, Pair<SortBy, Boolean>>) = m.entries.joinToString(";") { (k, v) -> "$k=${v.first.name}:${if (v.second) 1 else 0}" }
    fun decode(s: String?): Map<String, Pair<SortBy, Boolean>> = s.orEmpty().split(';').mapNotNull { part ->
        val key = part.substringBefore('=', ""); val v = part.substringAfter('=', "")
        val by = runCatching { SortBy.valueOf(v.substringBefore(':')) }.getOrNull()
        if (key.isEmpty() || by == null) null else key to (by to (v.substringAfter(':') == "1"))
    }.toMap()
}
