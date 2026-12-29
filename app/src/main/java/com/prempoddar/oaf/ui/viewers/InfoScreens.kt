package com.prempoddar.oaf.ui.viewers

import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R

import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.launch
import com.prempoddar.oaf.files.Installer
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.prempoddar.oaf.io.DocSource
import com.prempoddar.oaf.ui.CodeStyle
import com.prempoddar.oaf.ui.LocalPaper
import com.prempoddar.oaf.ui.ViewerScaffold
import com.prempoddar.oaf.ui.browser.humanSize
import com.prempoddar.oaf.ui.rememberChrome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

@Composable
private fun InfoRow(label: String, value: String, mono: Boolean = false) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = paper.muted, modifier = Modifier.width(120.dp))
        Text(value, style = if (mono) CodeStyle else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

internal class ApkInfo(
    val label: String, val icon: Drawable?, val pkg: String, val version: String, val code: Long, val minSdk: Int?, val targetSdk: Int?,
    val permissions: List<String>, val signer: String?, val installed: String?, val size: Long, val installedCode: Long? = null,
)

private fun sdkName(level: Int) = "API $level" + when (level) {
    29 -> " (Android 10)"; 30 -> " (Android 11)"; 31 -> " (Android 12)"; 32 -> " (Android 12L)"; 33 -> " (Android 13)"
    34 -> " (Android 14)"; 35 -> " (Android 15)"; 36 -> " (Android 16)"; 28 -> " (Android 9)"; 26, 27 -> " (Android 8)"; 24, 25 -> " (Android 7)"; 23 -> " (Android 6)"; 21, 22 -> " (Android 5)"
    else -> ""
}

/**
 * What an app package is, who signed it and what it asks for. Installing is left to the system
 * installer. [known] shows given details instead of reading the file (for drawing the screen in tests).
 */
@Composable
internal fun ApkScreen(source: DocSource, onBack: () -> Unit, known: ApkInfo? = null) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    var browsing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val apkUnreadable = stringResource(R.string.info_apk_unreadable)
    val apkReadFailed = stringResource(R.string.info_apk_read_failed)
    if (browsing) { ArchiveScreen(source, onBack = { browsing = false }, onOpen = {}); return }
    val info by produceState(known?.let { Result.success(it) }, source) {
        if (known != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = Installer.baseApk(source.local(context), context.cacheDir)
                val pm = context.packageManager
                val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
                val p: PackageInfo = pm.getPackageArchiveInfo(file.path, flags) ?: error(apkUnreadable)
                val app = p.applicationInfo!!.apply { sourceDir = file.path; publicSourceDir = file.path }
                val cert = p.signingInfo?.apkContentsSigners?.firstOrNull()
                val installed = runCatching { pm.getPackageInfo(p.packageName, 0).versionName }.getOrNull()
                ApkInfo(
                    app.loadLabel(pm).toString(), runCatching { app.loadIcon(pm) }.getOrNull(), p.packageName, p.versionName ?: "—",
                    p.longVersionCode, app.minSdkVersion, app.targetSdkVersion,
                    p.requestedPermissions?.toList().orEmpty().sorted(),
                    cert?.toByteArray()?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString(":") { b -> "%02X".format(java.util.Locale.US, b) } },
                    installed, source.local(context).length(), runCatching { pm.getPackageInfo(p.packageName, 0).longVersionCode }.getOrNull(),
                )
            }
        }
    }
    ViewerScaffold(
        title = source.name, subtitle = stringResource(R.string.info_android_app), chrome = rememberChrome(), autoHide = false, onBack = onBack,
        actions = {
            IconButton(onClick = tap { browsing = true }) { Icon(Icons.Rounded.FolderZip, stringResource(R.string.info_browse_inside)) }
            Box {
                IconButton(onClick = tap { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.info_install_with_other)) }, onClick = tap { menu = false; openElsewhere(context, source) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = tap { menu = false; shareSource(context, source) })
                }
            }
        },
    ) {
        val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 72.dp
        when (val r = info) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> r.fold(
                onFailure = { Text(it.message ?: apkReadFailed, color = paper.muted, modifier = Modifier.padding(24.dp).padding(top = top)) },
                onSuccess = { a ->
                    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top, bottom = 32.dp)) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                a.icon?.let { Image(it.toBitmap(144, 144).asImageBitmap(), null, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp))) }
                                Spacer(Modifier.width(16.dp))
                                Column {
                                    Text(a.label, style = MaterialTheme.typography.headlineSmall)
                                    Text(a.pkg, style = CodeStyle, color = paper.muted)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            InstallButton(source, a)
                            Spacer(Modifier.height(16.dp))
                            InfoRow(stringResource(R.string.info_version), "${a.version} (${a.code})")
                            a.installed?.let { InfoRow(stringResource(R.string.info_installed), stringResource(R.string.info_installed_version, it)) }
                            a.minSdk?.let { InfoRow(stringResource(R.string.info_needs), stringResource(R.string.info_sdk_or_newer, sdkName(it))) }
                            a.targetSdk?.let { InfoRow(stringResource(R.string.info_built_for), sdkName(it)) }
                            InfoRow(stringResource(R.string.common_size), humanSize(a.size))
                            a.signer?.let { InfoRow(stringResource(R.string.info_signed_by), "SHA-256 $it", mono = true) }
                            HorizontalDivider(Modifier.padding(vertical = 12.dp))
                            Text(stringResource(R.string.info_permissions_count, a.permissions.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        items(a.permissions) { perm ->
                            Text(perm.removePrefix("android.permission."), style = CodeStyle, modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                },
            )
        }
    }
}

private class FontInfo(val typeface: Typeface?, val fields: List<Pair<String, String>>)

/** The names and glyph count in a font file's sfnt tables, for the font screen. */
private fun fontFields(file: File): List<Pair<String, String>> {
    val bytes = file.readBytes()
    if (bytes.size < 12) return emptyList()
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
    val base = if (buf.getInt(0) == 0x74746366) buf.getInt(12) else 0 // ttcf: first font in the collection
    if (base < 0 || base + 12 > bytes.size) return emptyList()
    val tables = buf.getShort(base + 4).toInt() and 0xFFFF
    var nameAt = -1
    var maxpAt = -1
    for (i in 0 until tables) {
        val record = base + 12 + i * 16
        if (record + 16 > bytes.size) break
        when (buf.getInt(record)) {
            0x6E616D65 -> nameAt = buf.getInt(record + 8) // name
            0x6D617870 -> maxpAt = buf.getInt(record + 8) // maxp
        }
    }
    val fields = LinkedHashMap<String, String>()
    if (nameAt >= 0 && nameAt + 6 <= bytes.size) {
        val count = buf.getShort(nameAt + 2).toInt() and 0xFFFF
        val strings = nameAt + (buf.getShort(nameAt + 4).toInt() and 0xFFFF)
        val wanted = mapOf(1 to "Family", 2 to "Style", 6 to "PostScript", 5 to "Version", 9 to "Designer", 8 to "Maker", 0 to "Copyright", 13 to "Licence")
        for (i in 0 until count) {
            val record = nameAt + 6 + i * 12
            if (record + 12 > bytes.size) break
            val platform = buf.getShort(record).toInt() and 0xFFFF
            val language = buf.getShort(record + 4).toInt() and 0xFFFF
            val id = buf.getShort(record + 6).toInt() and 0xFFFF
            val label = wanted[id] ?: continue
            // English Windows names first, then the old Mac table.
            if (!((platform == 3 && language == 0x409) || (platform == 1 && language == 0))) continue
            val length = buf.getShort(record + 8).toInt() and 0xFFFF
            val start = strings + (buf.getShort(record + 10).toInt() and 0xFFFF)
            if (start < 0 || start + length > bytes.size) continue
            val text = String(bytes, start, length, if (platform == 3) Charsets.UTF_16BE else Charsets.ISO_8859_1).trim()
            if (text.isNotEmpty() && label !in fields) fields[label] = text
        }
    }
    if (maxpAt >= 0 && maxpAt + 6 <= bytes.size) fields["Glyphs"] = (buf.getShort(maxpAt + 4).toInt() and 0xFFFF).toString()
    return fields.map { it.key to it.value }
}

/** The engine's licence notices, shipped in the app's assets exactly as the engine has them. */
@Composable
fun NoticesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val files by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            listOf("NOTICE" to "licenses/PdfCraft/NOTICE", "ATTRIBUTION" to "licenses/PdfCraft/ATTRIBUTION.md")
                .mapNotNull { (name, path) ->
                    runCatching { context.assets.open(path).use { it.readBytes().decodeToString() } }.getOrNull()?.let { name to it }
                }
        }
    }
    ViewerScaffold(title = stringResource(R.string.info_pdfcraft_notices), subtitle = stringResource(R.string.info_licences), chrome = rememberChrome(), autoHide = false, onBack = onBack) {
        val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 72.dp
        when (val f = files) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top, bottom = 32.dp)) {
                f.forEach { (name, text) ->
                    item {
                        Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                        Text(text, style = CodeStyle, color = paper.muted)
                    }
                }
            }
        }
    }
}

/** A font's names and a preview at several sizes, with text you can change. */
@Composable
fun FontScreen(source: DocSource, onBack: () -> Unit) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val sampleDefault = stringResource(R.string.info_font_sample_text)
    var sample by remember(sampleDefault) { mutableStateOf(sampleDefault) }
    val fontUnsupported = stringResource(R.string.info_font_unsupported)
    val fontReadFailed = stringResource(R.string.info_font_read_failed)
    val info by produceState<Result<FontInfo>?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = source.local(context)
                val typeface = runCatching { Typeface.createFromFile(file) }.getOrNull()
                val fields = runCatching { fontFields(file) }.getOrDefault(emptyList())
                if (typeface == null && fields.isEmpty()) error(fontUnsupported)
                FontInfo(typeface, fields + ("Size" to humanSize(file.length())))
            }
        }
    }
    ViewerScaffold(title = source.name, subtitle = stringResource(R.string.info_font), chrome = rememberChrome(), autoHide = false, onBack = onBack, actions = {
        IconButton(onClick = tap { shareSource(context, source) }) { Icon(Icons.Rounded.Share, stringResource(R.string.common_share)) }
    }) {
        val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 72.dp
        when (val r = info) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> r.fold(
                onFailure = { Text(it.message ?: fontReadFailed, color = paper.muted, modifier = Modifier.padding(24.dp).padding(top = top)) },
                onSuccess = { f ->
                    val family = f.typeface?.let { FontFamily(it) }
                    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            OutlinedTextField(sample, { sample = it }, label = { Text(stringResource(R.string.info_sample_text)) }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(12.dp))
                        }
                        if (family != null) items(listOf(48, 32, 24, 18, 14, 11)) { size ->
                            Column {
                                Text("$size", style = MaterialTheme.typography.labelSmall, color = paper.faint)
                                Text(sample, style = TextStyle(fontFamily = family, fontSize = size.sp, color = paper.ink))
                            }
                        }
                        if (family != null) item {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                                Text(
                                    "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 !?&@#%(){}[]\nÀÉÎÕÜßæøñç€£¥",
                                    style = TextStyle(fontFamily = family, fontSize = 22.sp, lineHeight = 32.sp, color = paper.ink), modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                        items(f.fields) { (k, v) ->
                            // Field names come from fontFields in English; show them in the app's language.
                            val label = when (k) {
                                "Family" -> stringResource(R.string.info_font_family)
                                "Style" -> stringResource(R.string.info_font_style)
                                "Version" -> stringResource(R.string.info_version)
                                "PostScript" -> stringResource(R.string.info_font_postscript)
                                "Designer" -> stringResource(R.string.info_font_designer)
                                "Maker" -> stringResource(R.string.info_font_maker)
                                "Copyright" -> stringResource(R.string.info_font_copyright)
                                "Licence" -> stringResource(R.string.info_font_licence)
                                "Glyphs" -> stringResource(R.string.info_font_glyphs)
                                "Size" -> stringResource(R.string.common_size)
                                else -> k
                            }
                            InfoRow(label, v)
                        }
                    }
                },
            )
        }
    }
}

/** Install, Update or Reinstall, depending on what's on the phone; asks for permission first if needed. */
@Composable
private fun InstallButton(source: DocSource, a: ApkInfo) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var allowed by remember { mutableStateOf(Installer.allowed(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { allowed = Installer.allowed(context); onPauseOrDispose { } }
    var working by remember { mutableStateOf(false) }
    val label = when {
        a.installedCode == null -> stringResource(R.string.common_install)
        a.installedCode < a.code -> stringResource(R.string.info_update)
        a.installedCode == a.code -> stringResource(R.string.info_reinstall)
        else -> stringResource(R.string.info_install_older)
    }
    com.prempoddar.oaf.ui.design.BigButton(
        if (working) stringResource(R.string.info_preparing) else label,
        onClick = {
            val bundle = source.file?.let(Installer::isBundle) ?: (source.name.substringAfterLast('.').lowercase() in Installer.BUNDLES)
            if (!bundle) {
                working = true
                scope.launch {
                    val error = withContext(Dispatchers.IO) { runCatching { source.local(context) } }.fold({ f -> runCatching { Installer.openInstaller(context, f) }.exceptionOrNull() }, { it })
                    working = false
                    error?.let { android.widget.Toast.makeText(context, it.message ?: context.getString(R.string.info_install_failed), android.widget.Toast.LENGTH_LONG).show() }
                }
                return@BigButton
            }
            if (!allowed) { Installer.openPermission(context); return@BigButton }
            working = true
            scope.launch {
                val error = withContext(Dispatchers.IO) { runCatching { Installer.install(context, source.local(context)) }.exceptionOrNull() }
                working = false
                error?.let { android.widget.Toast.makeText(context, it.message ?: context.getString(R.string.info_install_failed), android.widget.Toast.LENGTH_LONG).show() }
            }
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = !working,
    )
    if (!allowed && (source.name.substringAfterLast('.').lowercase() in Installer.BUNDLES)) Text(
        stringResource(R.string.info_install_permission_note),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
    )
}
