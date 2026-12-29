package com.prempoddar.oaf.ui.browser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.prempoddar.oaf.R

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.prempoddar.oaf.files.FtpServer
import com.prempoddar.oaf.files.FtpSettings
import com.prempoddar.oaf.files.FtpShare
import com.prempoddar.oaf.ui.design.BigButton
import com.prempoddar.oaf.ui.design.CardGroup
import com.prempoddar.oaf.ui.design.CardSection
import com.prempoddar.oaf.ui.design.ExpressiveScaffold
import com.prempoddar.oaf.ui.design.IconTile
import com.prempoddar.oaf.ui.design.OptionGrid
import com.prempoddar.oaf.ui.design.OutlinedBigButton
import com.prempoddar.oaf.ui.design.PillTextField
import com.prempoddar.oaf.ui.design.SegmentedBar
import com.prempoddar.oaf.ui.design.SheetLabel
import com.prempoddar.oaf.ui.design.ToggleCard
import com.prempoddar.oaf.ui.design.tap
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Share this phone's files with computers and other devices on the same Wi-Fi (or this phone's
 * hotspot) over FTP: what's shared, who can sign in, and whether they can change things.
 */
@Composable
fun ShareScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val state by FtpShare.state.collectAsStateWithLifecycle()
    val stored by FtpShare.settings(context).collectAsStateWithLifecycle()
    val s = stored ?: return
    val busy = state.running || state.starting
    fun change(f: (FtpSettings) -> FtpSettings) = FtpShare.save(context, f(s))
    // Re-checked on return: granting access happens in system settings, off this screen.
    var access by remember { mutableStateOf(Storage.hasAllFilesAccess()) }
    LifecycleResumeEffect(Unit) { access = Storage.hasAllFilesAccess(); onPauseOrDispose { } }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) FtpShare.start(context) else FtpShare.update { it.copy(error = context.getString(FtpShare.NOTIFICATION_REQUIRED_RES)) }
    }
    fun start() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else FtpShare.start(context)
    }
    val password = remember(s.secret) { FtpShare.password(s) }
    var showPassword by remember { mutableStateOf(false) }
    // Local text for the fields being typed in: binding them straight to the saved
    // settings made keystrokes revert while the save caught up.
    var user by remember { mutableStateOf(s.user) }
    var port by remember { mutableStateOf(s.port.toString()) }

    ExpressiveScaffold(stringResource(R.string.browser_share_wifi), onBack = onBack) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { StatusCard(state, s, onStart = ::start, onStop = { FtpShare.stop(context) }, enabled = access) }
            if (!access) item {
                Text(
                    stringResource(R.string.browser_allow_files_first),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp),
                )
            }
            item {
                if (busy) Text(
                    stringResource(R.string.browser_stop_to_change), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 12.dp),
                )
                SheetLabel(stringResource(R.string.browser_what_to_share))
                val roots = remember { Storage.roots(context) }
                val wholePhone = stringResource(R.string.browser_whole_phone)
                val places = remember(roots, wholePhone) { listOf(Triple("", wholePhone, wholePhone)) + Storage.quickFolders().map { Triple(it.dir.path, it.labelRes?.let { r -> context.getString(r) } ?: it.label, it.label) } + roots.drop(1).map { Triple(it.dir.path, it.labelRes?.let { r -> context.getString(r) } ?: it.label, it.label) } }
                val everythingInStorage = stringResource(R.string.browser_everything_in_storage)
                val justThisFolder = stringResource(R.string.browser_just_this_folder)
                OptionGrid(places.map { it.first }, s.folder, enabled = { !busy }, onPick = { f -> change { it.copy(folder = f) } }) { f ->
                    val place = places.first { it.first == f }
                    Triple(
                        when { f.isEmpty() -> Icons.Rounded.Smartphone; roots.drop(1).any { it.dir.path == f } -> Icons.Rounded.SdStorage; else -> Icons.Rounded.Folder },
                        place.second, if (f.isEmpty()) everythingInStorage else File(f).name.takeUnless { place.third.startsWith(it, ignoreCase = true) } ?: justThisFolder,
                    )
                }
            }
            item {
                SheetLabel(stringResource(R.string.browser_what_others_can_do))
                SegmentedBar(listOf(false to stringResource(R.string.browser_open_and_change), true to stringResource(R.string.browser_only_open)), s.readOnly, enabled = !busy) { ro -> change { it.copy(readOnly = ro) } }
            }
            item {
                SheetLabel(stringResource(R.string.browser_who_can_sign_in))
                SegmentedBar(listOf(false to stringResource(R.string.browser_with_password), true to stringResource(R.string.browser_anyone_here)), s.anonymous, enabled = !busy) { a -> change { it.copy(anonymous = a) } }
                AnimatedVisibility(!s.anonymous) {
                    Column(Modifier.padding(top = 10.dp)) {
                        CardGroup {
                            CardSection {
                                PillTextField(
                                    user, { u ->
                                        user = u.filter { c -> !c.isWhitespace() }.take(32)
                                        change { it.copy(user = user) }
                                    }, stringResource(R.string.browser_user_name),
                                    enabled = !busy, clearable = false, isError = user.isBlank(),
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(stringResource(R.string.browser_password_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(if (showPassword) password else "•".repeat(password.length), style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
                                    }
                                    IconButton(onClick = tap { showPassword = !showPassword }) {
                                        Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (showPassword) stringResource(R.string.browser_hide_password) else stringResource(R.string.browser_show_password))
                                    }
                                    IconButton(enabled = !busy, onClick = tap { change { it.copy(secret = com.prempoddar.oaf.files.remote.Secrets.encrypt(FtpShare.newPassword())) }; showPassword = true }) {
                                        Icon(Icons.Rounded.Refresh, stringResource(R.string.browser_new_password))
                                    }
                                }
                            }
                        }
                    }
                }
                if (s.anonymous) Text(
                    if (s.readOnly) stringResource(R.string.browser_anyone_can_open) else stringResource(R.string.browser_anyone_can_open_change),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 8.dp, top = 8.dp),
                )
            }
            item {
                SheetLabel(stringResource(R.string.common_more))
                CardGroup {
                    ToggleCard(Icons.Rounded.Bedtime, stringResource(R.string.browser_keep_sharing_screen_off), stringResource(R.string.browser_keep_awake_desc), s.keepAwake, enabled = !busy) { k -> change { it.copy(keepAwake = k) } }
                    CardSection {
                        val n = port.toIntOrNull()
                        PillTextField(
                            port, { p ->
                                port = p.filter(Char::isDigit).take(5)
                                port.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { v -> change { it.copy(port = v) } }
                            },
                            stringResource(R.string.browser_port_label), enabled = !busy, clearable = false, isError = n == null || n !in 1024..65535,
                            supporting = stringResource(R.string.browser_port_supporting, FtpServer.DEFAULT_PORT),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
            }
            item { HowToConnect(state.addresses.firstOrNull()?.url ?: stringResource(R.string.browser_ftp_address_placeholder, s.port)) }
            if (state.log.isNotEmpty()) item {
                SheetLabel(stringResource(R.string.browser_activity_label))
                CardGroup {
                    CardSection {
                        state.log.take(12).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.browser_ftp_not_encrypted),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp, 16.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusCard(state: FtpShare.State, s: FtpSettings, onStart: () -> Unit, onStop: () -> Unit, enabled: Boolean) {
    val context = LocalContext.current
    val on = state.running
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(32.dp), color = if (on) scheme.primaryContainer else scheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.WifiTethering, container = if (on) scheme.primary else scheme.surfaceContainerHighest, tint = if (on) scheme.onPrimary else scheme.onSurfaceVariant, size = 52.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        when { on -> stringResource(R.string.browser_sharing_on); state.starting -> stringResource(R.string.browser_starting); else -> stringResource(R.string.browser_sharing_off) },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        when {
                            on && state.clients > 0 -> pluralStringResource(R.plurals.browser_connected_count, state.clients, state.clients)
                            on -> if (s.readOnly) stringResource(R.string.browser_others_can_open) else stringResource(R.string.browser_others_can_open_change)
                            else -> stringResource(R.string.browser_open_phone_files_wifi)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
                if (on) Box(Modifier.size(12.dp).background(scheme.primary, CircleShape))
            }
            if (on) {
                if (state.addresses.isEmpty()) Text(stringResource(R.string.browser_connect_wifi_address), style = MaterialTheme.typography.bodyMedium)
                state.addresses.forEach { a ->
                    Surface(shape = RoundedCornerShape(18.dp), color = scheme.surface.copy(alpha = 0.7f)) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (a.labelRes != 0) stringResource(a.labelRes) else a.label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                                Text(a.url, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                            }
                            IconButton(onClick = tap { copy(context, a.url) }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.browser_copy_address, if (a.labelRes != 0) stringResource(a.labelRes) else a.label)) }
                        }
                    }
                }
                state.addresses.firstOrNull()?.let { address ->
                    val qr by produceState<ImageBitmap?>(null, address.url) {
                        value = withContext(Dispatchers.Default) { qrBitmap(address.url) }
                    }
                    val qrBitmap = qr
                    if (qrBitmap != null) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
                            Image(qrBitmap, contentDescription = stringResource(R.string.browser_qr_code_for, address.url), modifier = Modifier.padding(10.dp).size(180.dp))
                        }
                        Text(stringResource(R.string.browser_scan_to_connect), style = MaterialTheme.typography.bodySmall, color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (s.anonymous) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, Modifier.size(18.dp))
                    Text(
                        if (s.anonymous) stringResource(R.string.browser_no_password_needed) else stringResource(R.string.browser_sign_in_as, s.user),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            state.error?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodyMedium) }
            if (on) OutlinedBigButton(stringResource(R.string.browser_stop_sharing), onStop, icon = Icons.Rounded.Stop)
            else BigButton(if (state.starting) stringResource(R.string.browser_starting) else stringResource(R.string.browser_start_sharing), onStart, icon = Icons.Rounded.WifiTethering, enabled = enabled && !state.starting && (s.anonymous || s.user.isNotBlank()))
        }
    }
}

@Composable
private fun HowToConnect(address: String) {
    SheetLabel(stringResource(R.string.browser_how_to_connect))
    CardGroup {
        Step(Icons.Rounded.Computer, stringResource(R.string.browser_windows_label), stringResource(R.string.browser_windows_step, address))
        Step(Icons.Rounded.Computer, stringResource(R.string.browser_mac_label), stringResource(R.string.browser_mac_step, address))
        Step(Icons.Rounded.Edit, stringResource(R.string.browser_anything_else), stringResource(R.string.browser_anything_else_step))
    }
}

@Composable
private fun Step(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun copy(context: android.content.Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(context.getString(R.string.browser_address_label), text))
}

private fun qrBitmap(text: String, size: Int = 512): ImageBitmap? = runCatching {
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    for (y in 0 until size) for (x in 0 until size) {
        pixels[y * size + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()
