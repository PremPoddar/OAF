package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.platform.LocalConfiguration

import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Computer
import com.prempoddar.oaf.ui.design.SheetActions
import com.prempoddar.oaf.ui.design.ToggleCard
import com.prempoddar.oaf.ui.design.CardSection
import com.prempoddar.oaf.ui.design.CardGroup
import com.prempoddar.oaf.ui.design.OptionGrid
import com.prempoddar.oaf.ui.design.SheetLabel
import com.prempoddar.oaf.ui.design.SheetHeader
import com.prempoddar.oaf.ui.design.ToolSheet
import com.prempoddar.oaf.ui.design.MiddleText
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prempoddar.oaf.AppGraph
import com.prempoddar.oaf.files.remote.RemoteEntry
import com.prempoddar.oaf.files.remote.RemoteFs
import com.prempoddar.oaf.files.remote.RemotePath
import com.prempoddar.oaf.files.remote.Remotes
import com.prempoddar.oaf.files.remote.Server
import com.prempoddar.oaf.format.Detector
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.design.ChoiceChips
import com.prempoddar.oaf.ui.design.EmptyState
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.SectionLabel
import com.prempoddar.oaf.ui.design.SettingsGroup
import com.prempoddar.oaf.ui.design.SettingsRow
import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date
import java.util.UUID

/** Saved servers, and adding or changing one. */
@Composable
fun NetworkScreen(onBack: () -> Unit, onOpenServer: (Server) -> Unit) {
    val servers by AppGraph.servers.list.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Server?>(null) }
    var adding by remember { mutableStateOf(false) }
    ExpressiveScaffold(
        stringResource(R.string.browser_network_title), onBack = onBack,
        floatingActionButton = { FloatingActionButton(onClick = tap { adding = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.browser_add_server)) } },
    ) { pad ->
        LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 96.dp)) {
            if (servers.isEmpty()) item {
                EmptyState(
                    Icons.Rounded.Lan, stringResource(R.string.browser_no_servers),
                    stringResource(R.string.browser_no_servers_body),
                    Modifier.padding(top = 32.dp),
                ) { TextButton(onClick = tap { adding = true }) { Text(stringResource(R.string.browser_add_server)) } }
            } else item {
                SettingsGroup(stringResource(R.string.browser_servers_label)) {
                    servers.sortedBy { it.name.lowercase() }.forEach { s ->
                        SettingsRow(s.name, s.address, if (s.type == Server.Type.SMB) Icons.Rounded.Storage else Icons.Rounded.Dns, onClick = { onOpenServer(s) }) {
                            IconButton(onClick = tap { editing = s }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.browser_change_server, s.name)) }
                        }
                    }
                }
                Text(
                    stringResource(R.string.browser_passwords_encrypted_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
    if (adding || editing != null) ServerDialog(editing, onDismiss = { adding = false; editing = null })
}

@Composable
internal fun ServerDialog(existing: Server?, onDismiss: () -> Unit) {
    var type by remember { mutableStateOf(existing?.type ?: Server.Type.SMB) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var host by remember { mutableStateOf(existing?.host.orEmpty()) }
    var port by remember { mutableStateOf(existing?.port?.toString().orEmpty()) }
    var path by remember { mutableStateOf(existing?.path?.takeIf { it != "/" }.orEmpty()) }
    var user by remember { mutableStateOf(existing?.user.orEmpty()) }
    // Left empty when changing a server, the saved password stays.
    var password by remember { mutableStateOf("") }
    var secure by remember { mutableStateOf(existing?.secure ?: false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val portNumber = port.toIntOrNull()
    val ok = host.isNotBlank() && (port.isEmpty() || portNumber in 1..65535) && (type != Server.Type.SMB || RemotePath.normal(path) != "/")
    var showPassword by remember { mutableStateOf(false) }
    val defaultPort = if (type == Server.Type.WEBDAV) (if (secure) 443 else 80) else type.port
    ToolSheet(onDismiss) {
        SheetHeader(Icons.Rounded.Lan, if (existing == null) stringResource(R.string.browser_add_server) else stringResource(R.string.browser_change_server, existing.name), stringResource(R.string.browser_server_dialog_subtitle))
        SheetLabel(stringResource(R.string.browser_kind_label))
        val windowsSharing = stringResource(R.string.browser_windows_sharing)
        val smbDesc = stringResource(R.string.browser_smb_desc)
        val sftpDesc = stringResource(R.string.browser_sftp_desc)
        val ftpDesc = stringResource(R.string.browser_ftp_desc)
        val webdavDesc = stringResource(R.string.browser_webdav_desc)
        OptionGrid(Server.Type.entries.toList(), type, onPick = { type = it; port = "" }) { t ->
            when (t) {
                Server.Type.SMB -> Triple(Icons.Rounded.Computer, windowsSharing, smbDesc)
                Server.Type.SFTP -> Triple(Icons.Rounded.Terminal, "SFTP", sftpDesc)
                Server.Type.FTP -> Triple(Icons.Rounded.Dns, "FTP", ftpDesc)
                Server.Type.WEBDAV -> Triple(Icons.Rounded.Cloud, "WebDAV", webdavDesc)
            }
        }
        SheetLabel(stringResource(R.string.browser_where_label))
        CardGroup {
            CardSection {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillTextField(host, { host = it.trim() }, stringResource(R.string.browser_address_label), Modifier.weight(2.2f), supporting = stringResource(R.string.browser_address_hint), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    PillTextField(port, { port = it.filter(Char::isDigit).take(5) }, stringResource(R.string.browser_port_label), Modifier.weight(1f), clearable = false, supporting = "$defaultPort", isError = port.isNotEmpty() && portNumber !in 1..65535, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                PillTextField(
                    path, { path = it }, if (type == Server.Type.SMB) stringResource(R.string.browser_shared_folder) else stringResource(R.string.browser_start_in_folder),
                    supporting = if (type == Server.Type.SMB) stringResource(R.string.browser_share_name_hint) else stringResource(R.string.browser_start_folder_hint),
                    isError = type == Server.Type.SMB && path.isNotEmpty() && RemotePath.normal(path) == "/",
                )
            }
            if (type == Server.Type.FTP || type == Server.Type.WEBDAV) ToggleCard(
                Icons.Rounded.Lock, if (type == Server.Type.FTP) stringResource(R.string.browser_encrypted_ftps) else stringResource(R.string.browser_encrypted_https),
                stringResource(R.string.browser_encrypted_desc), secure,
            ) { secure = it; port = "" }
        }
        SheetLabel(stringResource(R.string.browser_sign_in_label))
        CardGroup {
            CardSection {
                PillTextField(user, { user = it.trim() }, stringResource(R.string.browser_user_name), supporting = if (type == Server.Type.SFTP) null else stringResource(R.string.browser_guest_hint), leading = Icons.Rounded.Person)
                PillTextField(
                    password, { password = it }, stringResource(R.string.browser_password_label), clearable = false, leading = Icons.Rounded.Key,
                    supporting = if (existing?.secret?.isNotEmpty() == true) stringResource(R.string.browser_keep_saved_password) else stringResource(R.string.browser_password_encrypted_hint),
                    visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailing = { IconButton(onClick = tap { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (showPassword) stringResource(R.string.browser_hide_password) else stringResource(R.string.browser_show_password)) } },
                )
            }
        }
        SheetLabel(stringResource(R.string.common_name))
        PillTextField(name, { name = it }, stringResource(R.string.browser_shown_in_oaf), supporting = stringResource(R.string.browser_name_optional_hint))
        if (existing != null) TextButton(onClick = tap { confirmRemove = true }) {
            Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.browser_remove_this_server), color = MaterialTheme.colorScheme.error)
        }
        SheetActions(if (existing == null) stringResource(R.string.browser_add_server_action) else stringResource(R.string.common_save), Icons.Rounded.Check, ok, onCancel = onDismiss) {
            val s = Server(
                id = existing?.id ?: UUID.randomUUID().toString(), type = type,
                name = name.trim().ifEmpty { host.trim() }, host = host.trim(), port = portNumber ?: defaultPort,
                path = RemotePath.normal(path), user = user, secure = secure, secret = existing?.secret.orEmpty(),
            )
            AppGraph.servers.save(s, if (existing != null && password.isEmpty()) null else password)
            Haptics.confirm()
            onDismiss()
        }
    }
    if (confirmRemove && existing != null) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text(stringResource(R.string.browser_remove_server_title, existing.name)) },
        text = { Text(stringResource(R.string.browser_remove_server_body)) },
        confirmButton = { TextButton(onClick = tap { AppGraph.servers.remove(existing.id); confirmRemove = false; onDismiss() }) { Text(stringResource(R.string.common_remove), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/**
 * A folder on a server. Files open in OAF after a copy comes down to the phone; folders open in
 * place. Long-press (or the menu) to download, rename or delete; the button adds files.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun RemoteScreen(server: Server, onBack: () -> Unit, onOpen: (DocSource) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fs by remember { mutableStateOf<RemoteFs?>(null) }
    var path by rememberSaveable { mutableStateOf(RemotePath.normal(server.path)) }
    var entries by remember { mutableStateOf<List<RemoteEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<RemoteEntry?>(null) }
    var renaming by remember { mutableStateOf<RemoteEntry?>(null) }
    var deleting by remember { mutableStateOf<RemoteEntry?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var pendingUpload by remember { mutableStateOf<Pair<List<Uri>, List<String>>?>(null) }
    val start = RemotePath.normal(server.path)
    // False once the screen is gone: work finishing after that must not navigate or toast,
    // and a connection opened after that must be closed instead of leaked.
    var alive by remember { mutableStateOf(true) }
    val fsNow by rememberUpdatedState(fs)
    DisposableEffect(Unit) {
        onDispose {
            alive = false
            fsNow?.let { f ->
                Thread {
                    // Let a transfer already running finish before closing under it,
                    // but don't wait forever on a hung connection.
                    var waited = 0
                    while (busy != null && waited < 300) { runCatching { Thread.sleep(100) }; waited++ }
                    runCatching { f.close() }
                }.start()
            }
        }
    }

    suspend fun <T> io(label: String?, block: (RemoteFs) -> T): T? {
        val f = fs ?: return null
        // One connection does one thing at a time.
        busy?.let { Toast.makeText(context, context.getString(R.string.browser_wait_for_job, it), Toast.LENGTH_SHORT).show(); return null }
        busy = label
        return try {
            withContext(Dispatchers.IO) { block(f) }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (alive) {
                Haptics.reject()
                Toast.makeText(context, Remotes.explain(context, t), Toast.LENGTH_LONG).show()
            }
            null
        } finally { if (busy == label) busy = null }
    }

    suspend fun connect() {
        error = null
        try {
            // NonCancellable so a connection that finishes opening after leaving the
            // screen is handed back here and closed, not dropped on the floor.
            val opened = withContext(NonCancellable + Dispatchers.IO) {
                Remotes.connect(server, AppGraph.servers.password(server), AppGraph.servers.knownHosts)
            }
            if (alive) fs = opened else Thread { runCatching { opened.close() } }.start()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (alive) error = Remotes.explain(context, t)
        }
    }
    LaunchedEffect(server) { connect() }
    LaunchedEffect(fs, path, tick) {
        val f = fs ?: return@LaunchedEffect
        entries = null
        try {
            val listed = withContext(Dispatchers.IO) { Remotes.sorted(f.list(path)) }
            if (alive) { entries = listed; error = null }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (alive) error = Remotes.explain(context, t)
        }
    }
    BackHandler(path != start) { path = RemotePath.parent(path) }

    fun startUpload(uris: List<Uri>, replace: Boolean) {
        // The folder and listing as they are now; navigating mid-upload must not
        // redirect the remaining files.
        val into = path
        val existing = entries.orEmpty()
        scope.launch {
            busy?.let { Toast.makeText(context, context.getString(R.string.browser_wait_for_job, it), Toast.LENGTH_SHORT).show(); return@launch }
            var done = 0
            for ((i, uri) in uris.withIndex()) {
                if (!alive) break
                val src = DocSource.fromUri(context, uri)
                val clash = existing.firstOrNull { it.name == src.name }
                if (clash != null && (!replace || clash.dir)) continue
                val ok = io(if (uris.size > 1) context.getString(R.string.browser_uploading_count, src.name, i + 1, uris.size) else context.getString(R.string.browser_uploading_name, src.name)) { f ->
                    if (clash != null) f.delete(clash)
                    context.contentResolver.openInputStream(uri)!!.use { f.write(RemotePath.join(into, src.name), it, src.size) }
                    true
                }
                if (ok == true) done++
            }
            if (alive && done > 0) { Haptics.confirm(); tick++ }
        }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val here = entries.orEmpty().map { it.name }.toSet()
        val clashes = uris.map { DocSource.fromUri(context, it).name }.filter { it in here }
        // Never overwrite what's on the server without asking first.
        if (clashes.isEmpty()) startUpload(uris, replace = false) else pendingUpload = uris to clashes
    }

    /** A copy on the phone: in the cache to open, or in Downloads to keep. */
    fun fetch(e: RemoteEntry, keep: Boolean) = scope.launch {
        val dir = if (keep) File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "OAF Network").apply { mkdirs() }
        else File(context.cacheDir, "network/${server.id.take(8)}${RemotePath.parent(e.path).hashCode().toUInt()}").apply { mkdirs() }
        // A server-supplied name must stay inside the download folder.
        val safeName = e.name.substringAfterLast('/').substringAfterLast('\\')
        if (safeName.isBlank() || safeName == "." || safeName == "..") {
            Toast.makeText(context, R.string.browser_that_didnt_work, Toast.LENGTH_LONG).show()
            return@launch
        }
        val target = if (keep) com.prempoddar.oaf.files.FileOps.freeName(dir, safeName) else File(dir, safeName)
        if (target.canonicalFile.parentFile != dir.canonicalFile) return@launch
        val ok = io(context.getString(if (keep) R.string.browser_downloading_name else R.string.browser_opening_name, e.name)) { f ->
            if (!keep && target.exists() && target.length() == e.size && target.lastModified() >= e.modified) return@io true
            // Download beside the target and move into place, so a failed or cancelled
            // transfer never leaves a partial file that looks complete.
            val part = File(dir, safeName + ".part")
            try {
                f.read(e.path).use { input -> part.outputStream().use { input.copyTo(it) } }
                if (e.modified > 0) part.setLastModified(e.modified)
                if (!part.renameTo(target)) { part.copyTo(target, overwrite = true); part.delete() }
            } catch (t: Throwable) {
                part.delete()
                throw t
            }
            true
        }
        if (ok == true && alive) {
            if (keep) { Haptics.confirm(); Toast.makeText(context, R.string.browser_saved_oaf_network, Toast.LENGTH_SHORT).show() }
            else onOpen(DocSource.fromFile(target))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = tap { if (path != start) path = RemotePath.parent(path) else onBack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) } },
                title = {
                    Column {
                        Text(if (path == "/") server.name else RemotePath.name(path), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(server.name + path.takeIf { it != "/" }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    IconButton(onClick = tap { newFolder = true }, enabled = fs != null) { Icon(Icons.Rounded.CreateNewFolder, stringResource(R.string.browser_new_folder)) }
                    IconButton(onClick = tap { tick++ }, enabled = fs != null) { Icon(Icons.Rounded.Refresh, stringResource(R.string.common_refresh)) }
                },
            )
        },
        floatingActionButton = { if (fs != null) FloatingActionButton(onClick = tap { upload.launch(arrayOf("*/*")) }) { Icon(Icons.Rounded.CloudUpload, stringResource(R.string.browser_upload_here)) } },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            // One read for the branch and the list: a reload can clear it between two reads.
            val list = entries
            when {
                error != null && list == null -> EmptyState(Icons.Rounded.Lan, stringResource(R.string.browser_couldnt_open_server, server.name), error, Modifier.padding(top = 48.dp)) {
                    TextButton(onClick = tap {
                        error = null
                        if (fs == null) scope.launch { connect() } else tick++
                    }) { Text(stringResource(R.string.browser_try_again)) }
                }
                list == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                list.isEmpty() -> EmptyState(Icons.Rounded.CreateNewFolder, stringResource(R.string.browser_empty_folder), stringResource(R.string.browser_add_files_upload), Modifier.padding(top = 48.dp))
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    itemsIndexed(list, key = { i, e -> "$i:${e.path}" }) { _, e ->
                        val kind = remember(e.name, e.dir) { if (e.dir) null else runCatching { Detector.detect(e.name, null, ByteArray(0)).kind }.getOrNull() }
                        Box {
                            Row(
                                Modifier.fillMaxWidth().combinedClickable(
                                    onClick = { Haptics.tap(); if (e.dir) path = e.path else fetch(e, keep = false) },
                                    onLongClick = { menuFor = e },
                                ).padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                KindMark(kind)
                                Column(Modifier.weight(1f)) {
                                    MiddleText(e.name, MaterialTheme.typography.titleMedium)
                                    val date = if (e.modified > 0) dateMedium(LocalConfiguration.current.locales[0], e.modified) else null
                                    Text(listOfNotNull(if (e.dir) stringResource(R.string.browser_folder_label) else humanSize(e.size), date).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = tap { menuFor = e }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.browser_more_for, e.name)) }
                            }
                            DropdownMenu(menuFor == e, onDismissRequest = { menuFor = null }) {
                                if (!e.dir) DropdownMenuItem(text = { Text(stringResource(R.string.browser_download_to_phone)) }, onClick = tap { menuFor = null; fetch(e, keep = true) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.common_rename)) }, onClick = tap { menuFor = null; renaming = e })
                                DropdownMenuItem(text = { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }, onClick = tap { menuFor = null; deleting = e })
                            }
                        }
                    }
                }
            }
            busy?.let { label ->
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }

    renaming?.let { e ->
        var name by remember(e) { mutableStateOf(e.name) }
        val clash = entries.orEmpty().any { it.path != e.path && it.name == name.trim() }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.common_rename)) },
            text = {
                PillTextField(
                    name, { name = it }, stringResource(R.string.common_name),
                    isError = clash, supporting = if (clash) stringResource(R.string.browser_name_taken) else null,
                )
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && name.trim() != e.name && '/' !in name && name.trim() != "." && name.trim() != ".." && !clash, onClick = tap {
                    renaming = null
                    scope.launch { if (io(context.getString(R.string.browser_renaming_job)) { it.rename(e.path, RemotePath.join(RemotePath.parent(e.path), name.trim())) } != null) tick++ }
                }) { Text(stringResource(R.string.common_rename)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.browser_delete_name_title, e.name)) },
            text = { Text(if (e.dir) stringResource(R.string.browser_delete_remote_folder_body) else stringResource(R.string.browser_delete_remote_file_body)) },
            confirmButton = {
                TextButton(onClick = tap {
                    deleting = null
                    scope.launch { if (io(context.getString(R.string.browser_deleting_name, e.name)) { it.delete(e) } != null) { Haptics.confirm(); tick++ } }
                }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (newFolder) {
        var name by remember { mutableStateOf("") }
        val clash = entries.orEmpty().any { it.name == name.trim() }
        AlertDialog(
            onDismissRequest = { newFolder = false },
            title = { Text(stringResource(R.string.browser_new_folder)) },
            text = {
                PillTextField(
                    name, { name = it }, stringResource(R.string.common_name),
                    isError = clash, supporting = if (clash) stringResource(R.string.browser_name_taken) else null,
                )
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && '/' !in name && name.trim() != "." && name.trim() != ".." && !clash, onClick = tap {
                    newFolder = false
                    scope.launch { if (io(context.getString(R.string.browser_making_folder)) { it.mkdir(RemotePath.join(path, name.trim())) } != null) tick++ }
                }) { Text(stringResource(R.string.browser_make_action)) }
            },
            dismissButton = { TextButton(onClick = { newFolder = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    pendingUpload?.let { (uris, clashes) ->
        AlertDialog(
            onDismissRequest = { pendingUpload = null },
            title = { Text(stringResource(R.string.browser_conflict_title, clashes.first())) },
            text = { Text(stringResource(R.string.browser_remote_replace_body)) },
            confirmButton = {
                Row {
                    TextButton(onClick = tap { pendingUpload = null; startUpload(uris, replace = false) }) { Text(stringResource(R.string.browser_skip_action)) }
                    TextButton(onClick = tap { pendingUpload = null; startUpload(uris, replace = true) }) { Text(stringResource(R.string.common_replace)) }
                }
            },
            dismissButton = { TextButton(onClick = { pendingUpload = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}
