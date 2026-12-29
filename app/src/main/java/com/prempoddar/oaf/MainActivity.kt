package com.prempoddar.oaf

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.data.AppLocale
import androidx.lifecycle.lifecycleScope
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.data.viewerModeFor
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.OafTheme
import com.prempoddar.oaf.ui.browser.BinScreen
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.prempoddar.oaf.ui.OAF_BRAND
import com.prempoddar.oaf.ui.browser.AppsScreen
import com.prempoddar.oaf.ui.browser.Category
import com.prempoddar.oaf.ui.browser.CategoryScreen
import com.prempoddar.oaf.ui.browser.FilesHome
import com.prempoddar.oaf.ui.browser.FolderScreen
import com.prempoddar.oaf.ui.browser.HomeTarget
import com.prempoddar.oaf.ui.browser.RecentsScreen
import com.prempoddar.oaf.ui.browser.ScanShortcutScreen
import com.prempoddar.oaf.ui.browser.SettingsScreen
import com.prempoddar.oaf.ui.browser.Storage
import com.prempoddar.oaf.ui.design.AboutScreen
import com.prempoddar.oaf.ui.design.Appearance
import com.prempoddar.oaf.ui.design.AppearanceScreen
import com.prempoddar.oaf.ui.design.Credit
import com.prempoddar.oaf.ui.design.LayeredIcon
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.viewers.NoticesScreen
import com.prempoddar.oaf.ui.update.UpdateDialog
import com.prempoddar.oaf.update.Updater
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import kotlinx.coroutines.launch
import com.prempoddar.oaf.ui.browser.StorageScreen
import com.prempoddar.oaf.ui.viewers.ViewerHost
import java.net.URLEncoder

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    /** A file another app asked us to open. */
    private val incoming = mutableStateOf<DocSource?>(null)
    /** A launcher shortcut waiting to open its screen. */
    private val shortcut = mutableStateOf<ShortcutAction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.prempoddar.oaf.ui.design.Haptics.attach(window.decorView)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings: OafSettings? by AppGraph.prefs.settings.collectAsStateWithLifecycle(null)
            val s = settings ?: return@setContent
            OafTheme(s.appearance) {
                OafNav(s, incoming, ::finish, shortcut = shortcut)
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        com.prempoddar.oaf.media.Pip.active.value = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        com.prempoddar.oaf.media.Pip.onLeave?.invoke()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /**
     * MainActivity is exported (files are opened with it), so any app can send it the
     * internal FTP-notification and launcher-shortcut actions. Honour the FTP action only
     * while sharing is actually running (the notification only exists then), and shortcut
     * actions only when the referrer is a launcher/home app, so another app cannot steer
     * OAF onto the share or scan screen. (A determined sender can forge the referrer extra;
     * this stops casual spoofing, and the screens themselves expose no data or controls
     * beyond what the user sees and confirms.)
     */
    private fun fromLauncher(): Boolean {
        val host = referrer?.host ?: return false
        if (host == "android" || host == packageName) return true
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching {
            packageManager.queryIntentActivities(home, 0).any { it.activityInfo.packageName == host }
        }.getOrDefault(false)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (intent.action == com.prempoddar.oaf.files.FtpService.OPEN) {
            val share = com.prempoddar.oaf.files.FtpShare.state.value
            if (share.running || share.starting) com.prempoddar.oaf.files.FtpShare.openScreen.value = true
            return
        }
        ShortcutAction.fromIntent(intent.action)?.let { if (fromLauncher()) shortcut.value = it; return }
        val uri: Uri = when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        } ?: return
        // Read now, while the other app's permission is fresh; see DocSource.received.
        val type = intent.type
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val source = DocSource.received(this@MainActivity, uri, type)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { incoming.value = source }
        }
    }
}

/**
 * OAF's screens and the way between them, shared by the app itself and by [PickActivity], where
 * another app is choosing a file ([picker] is set then).
 */
@androidx.compose.runtime.Composable
internal fun OafNav(
    s: OafSettings, incoming: androidx.compose.runtime.MutableState<DocSource?>, finish: () -> Unit,
    picker: com.prempoddar.oaf.pick.PickRequest? = null,
    shortcut: androidx.compose.runtime.MutableState<ShortcutAction?>? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var checking by remember { mutableStateOf(false) }
    // Stores update their own apps, so OAF only offers this for copies it can replace.
    fun selfManaged() = picker == null && !Updater.managedByStore(context)
    val latestMsg = stringResource(R.string.core_update_latest)
    val checkFailedMsg = stringResource(R.string.core_update_check_failed)
    val checkNow: () -> Unit = {
        if (!checking) {
            checking = true
            scope.launch {
                val result = runCatching { Updater.check(context) }
                checking = false
                result.onSuccess { found ->
                    Updater.markChecked(context)
                    if (found != null) update = found
                    else android.widget.Toast.makeText(context, latestMsg, android.widget.Toast.LENGTH_SHORT).show()
                }.onFailure {
                    android.widget.Toast.makeText(context, checkFailedMsg, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (!selfManaged() || !s.autoUpdate || !Updater.autoCheckDue(context)) return@LaunchedEffect
        runCatching { Updater.check(context) }.onSuccess { found ->
            Updater.markChecked(context)
            if (found != null) update = found
        }
    }
    fun open(source: DocSource, outside: Boolean = false) {
        // Picking for another app: the file goes back to it rather than opening here.
        if (picker != null) { picker.offer(context, source); return }
        nav.navigate("view/" + URLEncoder.encode(AppGraph.put(source), "UTF-8") + "?outside=$outside")
    }
    LaunchedEffect(incoming.value) { incoming.value?.let { open(it, outside = true); incoming.value = null } }
    // The sharing notification opens its screen.
    val openShare by com.prempoddar.oaf.files.FtpShare.openScreen.collectAsStateWithLifecycle()
    LaunchedEffect(openShare) { if (openShare && picker == null) { com.prempoddar.oaf.files.FtpShare.openScreen.value = false; nav.navigate("share") { launchSingleTop = true } } }
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    fun go(t: HomeTarget) = when (t) {
        is HomeTarget.Folder -> nav.navigate("folder/${enc(t.dir.path)}?search=${t.search}&focus=${enc(t.focus.orEmpty())}")
        is HomeTarget.Of -> nav.navigate("category/${t.category.name}")
        HomeTarget.Apps -> nav.navigate("apps")
        HomeTarget.Bin -> nav.navigate("bin")
        HomeTarget.Storage -> nav.navigate("storage")
        HomeTarget.Settings -> nav.navigate("settings")
        HomeTarget.Network -> nav.navigate("network")
        HomeTarget.Share -> nav.navigate("share")
        HomeTarget.Recents -> nav.navigate("recents")
        HomeTarget.Batch -> nav.navigate("batch")
        HomeTarget.PdfTools -> nav.navigate("pdftools")
        is HomeTarget.PdfToolTarget -> nav.navigate("pdftool/${t.tool.name}")
    }
    val back: () -> Unit = { nav.popBackStack() }
    LaunchedEffect(shortcut?.value) {
        val action = shortcut?.value ?: return@LaunchedEffect
        shortcut.value = null
        when (action) {
            ShortcutAction.SCAN -> nav.navigate("scan") { launchSingleTop = true }
            ShortcutAction.SEARCH -> {
                val root = Storage.roots(context).firstOrNull()?.dir
                if (root != null) nav.navigate("folder/${enc(root.path)}?search=true&focus=") { launchSingleTop = true; popUpTo("browser") }
            }
            ShortcutAction.RECENTS -> nav.navigate("recents") { launchSingleTop = true }
        }
    }
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
    NavHost(
        nav, picker?.startRoute ?: "browser",
        enterTransition = { slideInHorizontally { it / 6 } + fadeIn() }, exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() }, popExitTransition = { slideOutHorizontally { it / 6 } + fadeOut() },
    ) {
        composable("browser") { FilesHome(onOpen = ::open, onGo = ::go) }
        composable("recents") { RecentsScreen(onOpen = ::open, onBack = back) }
        composable("scan") {
            ScanShortcutScreen(
                onOpen = { source ->
                    if (picker != null) picker.offer(context, source)
                    else nav.navigate("view/" + URLEncoder.encode(AppGraph.put(source), "UTF-8") + "?outside=false") { popUpTo("browser") }
                },
                onDone = back,
            )
        }
        composable(
            "folder/{path}?search={search}&focus={focus}",
            arguments = listOf(navArgument("search") { type = NavType.BoolType; defaultValue = false }, navArgument("focus") { type = NavType.StringType; defaultValue = "" }),
        ) { e ->
            val path = java.net.URLDecoder.decode(e.arguments!!.getString("path")!!, "UTF-8")
            val focus = java.net.URLDecoder.decode(e.arguments!!.getString("focus").orEmpty(), "UTF-8").ifEmpty { null }
            FolderScreen(java.io.File(path), e.arguments!!.getBoolean("search"), focus, onOpen = ::open, onBack = back)
        }
        composable("category/{c}") { e -> CategoryScreen(Category.valueOf(e.arguments!!.getString("c")!!), onOpen = ::open, onBack = back) }
        composable("apps") { AppsScreen(onBack = back) }
        composable("bin") { BinScreen(onBack = back, onShow = { f -> go(HomeTarget.Folder(f.parentFile ?: f, focus = f.name)) }) }
        composable("batch") { com.prempoddar.oaf.ui.edit.BatchScreen(onBack = back) }
        composable("share") { com.prempoddar.oaf.ui.browser.ShareScreen(onBack = back) }
        composable("pdftools") {
            com.prempoddar.oaf.ui.pdf.PdfToolsScreen(
                onOpen = ::open, onTool = { nav.navigate("pdftool/${it.name}") }, onBack = back,
            )
        }
        composable("pdftool/{tool}") { e ->
            com.prempoddar.oaf.ui.pdf.PdfToolScreen(
                com.prempoddar.oaf.pdf.PdfTool.valueOf(e.arguments!!.getString("tool")!!), onBack = back,
            )
        }
        composable("network") { com.prempoddar.oaf.ui.browser.NetworkScreen(onBack = back, onOpenServer = { sv -> nav.navigate("remote/${sv.id}") }) }
        composable("remote/{id}") { e ->
            val server = AppGraph.servers.get(e.arguments!!.getString("id")!!)
            if (server == null) LaunchedEffect(Unit) { back() } else com.prempoddar.oaf.ui.browser.RemoteScreen(server, onBack = back, onOpen = ::open)
        }
        composable("storage") { StorageScreen(onBack = back, onShow = { f -> go(HomeTarget.Folder(f.parentFile ?: f, focus = f.name)) }) }
        composable("settings") {
            SettingsScreen(
                onBack = back, onAppearance = { nav.navigate("appearance") }, onAbout = { nav.navigate("about") },
                onBin = { nav.navigate("bin") }, onStorage = { nav.navigate("storage") },
                onThumbnails = { nav.navigate("thumbnails") }, onCheckUpdates = checkNow,
                checking = checking,
            )
        }
        composable("thumbnails") {
            com.prempoddar.oaf.ui.browser.ThumbnailsScreen(onBack = back)
        }
        composable("appearance") {
            val scope = rememberCoroutineScope()
            AppearanceScreen(s.appearance, OAF_BRAND, onChange = { a -> scope.launch { AppGraph.prefs.update { it.copy(appearance = a) } } }, onBack = back)
        }
        composable("about") {
            AboutScreen(
                "OAF", stringResource(R.string.core_about_tagline),
                icon = { LayeredIcon(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground) },
                credits = listOf(
                    Credit("pdf.js", "Apache 2.0"),
                    Credit("docx-preview", "Apache 2.0"), Credit("JSZip", "MIT"), Credit("SheetJS", "Apache 2.0"),
                    Credit("PdfCraft for Android", "MIT OR Apache-2.0"), Credit("Apache POI", "Apache 2.0"),
                    Credit("Apache Commons Compress", "Apache 2.0"), Credit("XZ for Java", stringResource(R.string.core_credit_public_domain)),
                    Credit("junrar", stringResource(R.string.core_credit_unrar)), Credit("commonmark-java", "BSD 2-Clause"),
                    Credit("AndroidSVG", "Apache 2.0"), Credit("AndroidX Media3", "Apache 2.0"),
                    Credit("ZXing", "Apache 2.0"),
                    Credit("Apache Commons Net", "Apache 2.0"), Credit("JSch", "BSD"), Credit("SMBJ", "Apache 2.0"), Credit("OkHttp", "Apache 2.0"),
                    Credit("Literata, Inter, JetBrains Mono", "SIL Open Font License"),
                    Credit("Vazirmatn", "SIL Open Font License"),
                ),
                onBack = back,
                extra = {
                    SettingsGroup(stringResource(R.string.core_licences)) {
                        SettingsRow(stringResource(R.string.core_pdfcraft_notices), stringResource(R.string.core_pdfcraft_notices_summary), Icons.Rounded.Code, onClick = { nav.navigate("notices") })
                    }
                },
            )
        }
        composable("notices") { NoticesScreen(onBack = back) }
        composable("view/{key}?outside={outside}", arguments = listOf(navArgument("outside") { type = NavType.BoolType; defaultValue = false })) { e ->
            val key = java.net.URLDecoder.decode(e.arguments!!.getString("key")!!, "UTF-8")
            // Kept for the life of this screen: a new source on every redraw would start loading again.
            val source = remember(key) { AppGraph.get(key) ?: DocSource.fromUri(context, Uri.parse(key)).also { AppGraph.put(it) } }
            // Opened from another app: back (button or swipe) returns there instead of to OAF's home,
            // even after a detour such as Android's installer. Kept in the route, so it survives
            // OAF being recreated meanwhile. If OAF was already open, it steps back behind that app.
            val leave = e.arguments!!.getBoolean("outside")
            val onBack: () -> Unit = {
                when {
                    !leave -> nav.popBackStack()
                    nav.previousBackStackEntry?.destination?.route == "browser" -> finish()
                    else -> { nav.popBackStack(); (context as? android.app.Activity)?.moveTaskToBack(true) }
                }
            }
            BackHandler(leave) { onBack() }
            // Pages can be light or dark on their own; the app around them keeps its look.
            val pageMode = s.viewerModeFor(source.uri.toString())
            OafTheme(s.appearance.copy(mode = if (pageMode == Appearance.Mode.SYSTEM) s.appearance.mode else pageMode)) {
                ViewerHost(source, onBack = onBack, onOpen = ::open)
            }
        }
    }
    if (picker == null) update?.let { UpdateDialog(it, onDismiss = { update = null }) }
    if (picker != null && !picker.selecting) com.prempoddar.oaf.pick.PickBanner(picker, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
    }
}
