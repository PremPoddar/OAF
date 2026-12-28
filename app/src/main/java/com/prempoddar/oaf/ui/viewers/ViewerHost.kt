package com.prempoddar.oaf.ui.viewers

import androidx.compose.material.icons.rounded.Lock
import com.prempoddar.oaf.ui.rememberChrome
import com.prempoddar.oaf.ui.ViewerScaffold
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.data.OafSettings
import com.prempoddar.oaf.data.viewerModeAt
import com.prempoddar.oaf.engine.Engines
import com.prempoddar.oaf.io.DocSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Works out what the file is, remembers it in Recents, and hands it to the right viewer. */
@Composable
fun ViewerHost(source: DocSource, onBack: () -> Unit, onOpen: (DocSource) -> Unit) {
    val context = LocalContext.current
    val settings by AppGraph.prefs.settings.collectAsStateWithLifecycle(null)
    val keepOn = settings?.keepScreenOn == true
    DisposableEffect(keepOn) {
        val window = context.findActivity()?.window
        if (keepOn && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        } else onDispose { }
    }
    // Null while checking; a failure means the file can't be read at all.
    val detected by produceState<Result<DocSource>?>(null, source) {
        value = withContext(Dispatchers.IO) {
            // A link streams in the player; there's nothing to check by reading it first.
            runCatching { if (!source.isStream) source.open(context).close() }.fold(
                onSuccess = { Result.success(runCatching { source.detect(context) }.getOrElse { source }) },
                onFailure = { Result.failure(it) },
            )
        }
    }
    val failed = detected?.exceptionOrNull()
    if (failed != null) {
        // Usually a file from another app whose permission has run out, opened from Recents.
        LaunchedEffect(source) { AppGraph.prefs.update { st -> st.copy(recents = st.recents.filter { it.uri != source.uri.toString() }) } }
        ViewerScaffold(title = source.name, chrome = rememberChrome(), autoHide = false, onBack = onBack) {
            com.prempoddar.oaf.ui.design.EmptyState(
                androidx.compose.material.icons.Icons.Rounded.Lock, stringResource(R.string.viewer_cant_open_any_more),
                if (failed is SecurityException) stringResource(R.string.viewer_permission_expired) else (failed.message ?: stringResource(R.string.viewer_moved_or_deleted)),
                Modifier.fillMaxSize(),
            )
        }
        return
    }
    val s = detected?.getOrNull()
    if (s == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // Links usually stop working once the app that offered them closes, so they aren't kept in Recents.
    LaunchedEffect(s) { if (!s.isStream) AppGraph.prefs.opened(s.uri.toString(), s.name, s.kind.name) }
    // Where another engine can open the file too, a button in the title bar swaps between them.
    var other by remember(s) { mutableStateOf(false) }
    val alternative = com.prempoddar.oaf.engine.WebEngine.pageFor(s.kind)
    val switch = alternative?.let { (_, label) ->
        com.prempoddar.oaf.ui.EngineSwitch(if (other) stringResource(R.string.viewer_own_viewer) else label) { other = !other }
    }
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.CompositionLocalProvider(
        com.prempoddar.oaf.ui.LocalEngineSwitch provides switch,
        com.prempoddar.oaf.ui.LocalViewerMode provides { mode ->
            scope.launch { AppGraph.prefs.update { it.viewerModeAt(s.uri.toString(), mode) } }
        },
    ) {
        if (other) com.prempoddar.oaf.engine.WebEngine.viewer(s.kind)!!(s, onBack, onOpen)
        else Engines.viewerFor(s.kind)(s, onBack, onOpen)
    }
}

private fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
