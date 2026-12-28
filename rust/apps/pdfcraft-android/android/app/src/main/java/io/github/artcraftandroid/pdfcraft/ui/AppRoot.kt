package io.github.artcraftandroid.pdfcraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.ui.home.HomeRoot
import io.github.artcraftandroid.pdfcraft.ui.home.SettingsScreen
import io.github.artcraftandroid.pdfcraft.ui.viewer.CertSignScreen
import io.github.artcraftandroid.pdfcraft.ui.viewer.CreateIdScreen
import io.github.artcraftandroid.pdfcraft.ui.viewer.IdPasswordDialog
import io.github.artcraftandroid.pdfcraft.ui.viewer.SignFieldChoiceDialog
import io.github.artcraftandroid.pdfcraft.ui.viewer.SignaturePadScreen
import io.github.artcraftandroid.pdfcraft.ui.viewer.ViewerScreen

/** Home or the viewer, and everything that can come over them: tools, settings, dialogs, snackbars. */
@Composable
fun AppRoot(
    vm: AppViewModel,
    onBrowse: () -> Unit,
    onPickSignatureImage: () -> Unit,
    /** What the screen shows while no document is open (OAF shows its own, not Home). */
    empty: @Composable () -> Unit = { HomeRoot(vm, onBrowse) },
    /** What Back does when a document is open (OAF leaves its PDF screen). */
    onClose: () -> Unit = { vm.requestClose {} },
) {
    val c = pdfColors
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) {
        for (m in vm.messages) {
            val result = snackbar.showSnackbar(
                m.text, actionLabel = m.actionLabel, withDismissAction = m.actionLabel == null,
                duration = if (m.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) m.action?.invoke()
        }
    }
    val doc = vm.document
    // "A new file" for a set password asks for its name before making the copy.
    var namingProtectedCopy by remember { mutableStateOf<AppViewModel.PasswordChoice?>(null) }
    // outside the viewer (which sets its own) the bar icons follow the app's theme, not the system's
    val view = androidx.compose.ui.platform.LocalView.current
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    androidx.compose.runtime.SideEffect {
        val window = activity?.window ?: return@SideEffect
        if (doc == null) {
            val insets = androidx.core.view.WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !c.dark
            insets.isAppearanceLightNavigationBars = !c.dark
        }
    }
    // Back in the viewer closes the document (saving it) and returns to Home
    androidx.activity.compose.BackHandler(enabled = doc != null && vm.toolScreen == null) { onClose() }
    // sideways, the camera cutout and the navigation bar sit at the sides: content stays between
    // them, on black, as the reference's does. With Extra Features' status bar in documents the
    // page goes under the camera too, as it does upright (#45): the viewer is laid out full width
    // and keeps its bars clear of the camera itself.
    val fullWidthViewer = doc != null && vm.statusBarInDocuments
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (fullWidthViewer && doc != null) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))) { ViewerScreen(vm, doc, onClose) }
        }
        Box(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .then(if (fullWidthViewer) Modifier else Modifier.background(c.surface)),
        ) {
            when {
                fullWidthViewer -> Unit
                doc != null -> ViewerScreen(vm, doc, onClose)
                else -> empty()
            }
            // here rather than in the file's row: a sheet inside a scrolling list has no height to fill
            if (doc == null) vm.fileSheet?.let { (r, recent) -> io.github.artcraftandroid.pdfcraft.ui.home.FileSheet(vm, r, recent) { vm.fileSheet = null } }
            vm.toolScreen?.let { ToolScreenHost(vm, it) }
            vm.signaturePad?.let { SignaturePadScreen(vm, it, onPickSignatureImage) }
            vm.certSign?.let { CertSignScreen(vm, it) }
            if (vm.idCreate) CreateIdScreen(vm)
            if (vm.settingsOpen) SettingsScreen(vm)
            if (vm.showLicences) LicencesScreen(vm)

            if (vm.opening) CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp, start = 8.dp, end = 8.dp))

            vm.passwordRequest?.let { req -> PasswordDialog(vm, req, onCancel = { vm.answerPassword(null); onClose() }) }
            vm.idImport?.let { IdPasswordDialog(vm, it) }
            vm.signFieldChoice?.let { (d, w) -> SignFieldChoiceDialog(vm, d, w) }
            if (vm.authorPrompt) {
                var name by remember { mutableStateOf("") }
                PdfDialog(
                    onDismiss = { vm.authorPrompt = false }, title = stringResource(R.string.home_author_title),
                    confirm = stringResource(R.string.common_save), onConfirm = { vm.toolPrefs.author = name.trim(); vm.authorPrompt = false; vm.prefsChanged++ },
                    dismiss = stringResource(R.string.root_skip),
                ) {
                    Text(stringResource(R.string.root_author_prompt_body), color = c.text, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    PdfField(name, { name = it }, stringResource(R.string.common_your_name))
                }
            }
            vm.closePrompt?.let { p ->
                PdfDialog(
                    onDismiss = { vm.answerClose(null) },
                    title = stringResource(R.string.root_close_title),
                    confirm = stringResource(R.string.common_save),
                    onConfirm = { vm.answerClose(true) },
                    neutral = stringResource(R.string.root_discard),
                    onNeutral = { vm.answerClose(false) },
                    dismiss = stringResource(R.string.common_cancel),
                    onDismissButton = { vm.answerClose(null) },
                ) { Text(stringResource(R.string.root_close_body, p.doc.name), color = c.text, fontSize = 14.sp) }
            }
            vm.passwordChoice?.let { choice ->
                PdfDialog(
                    onDismiss = { vm.dismissPasswordChoice() },
                    title = stringResource(if (choice.set) R.string.common_tool_set_password else R.string.common_tool_remove_password),
                    confirm = choice.doc.source?.takeIf { choice.doc.writable }?.let { stringResource(R.string.password_choice_this_file) },
                    onConfirm = { vm.answerPasswordChoice(true) },
                    neutral = stringResource(R.string.password_choice_new_copy),
                    onNeutral = {
                        if (choice.set) { namingProtectedCopy = choice; vm.dismissPasswordChoice() }
                        else vm.answerPasswordChoice(false)
                    },
                    dismiss = stringResource(R.string.common_cancel),
                    onDismissButton = { vm.dismissPasswordChoice() },
                ) {
                    Text(
                        stringResource(if (choice.set) R.string.password_choice_set_body else R.string.password_choice_remove_body),
                        color = c.text, fontSize = 14.sp,
                    )
                }
            }
            namingProtectedCopy?.let { choice ->
                val defaultName = stringResource(R.string.files_name_protected, choice.doc.title)
                var name by remember(choice) { mutableStateOf(defaultName) }
                PdfDialog(
                    onDismiss = { namingProtectedCopy = null },
                    title = stringResource(R.string.password_copy_name_title),
                    confirm = stringResource(R.string.common_save),
                    confirmEnabled = name.isNotBlank(),
                    onConfirm = {
                        namingProtectedCopy = null
                        vm.protect(choice.doc, requireNotNull(choice.password), name = name.trim())
                    },
                ) { PdfField(name, { name = it }, stringResource(R.string.common_file_name)) }
            }
            vm.unlockPasswordDoc?.let { d ->
                var pw by remember(d) { mutableStateOf("") }
                PdfDialog(
                    onDismiss = { vm.answerUnlockPassword(null) },
                    title = stringResource(R.string.unlock_password_title),
                    confirm = stringResource(R.string.common_ok),
                    onConfirm = { vm.answerUnlockPassword(pw) },
                ) {
                    Text(stringResource(R.string.unlock_password_body, d.name), color = c.text, fontSize = 14.sp)
                    PdfField(pw, { pw = it }, stringResource(R.string.unlock_password_hint), password = true, error = vm.unlockPasswordWrong)
                    if (vm.unlockPasswordWrong) Text(stringResource(R.string.unlock_password_wrong), color = c.red, fontSize = 13.sp)
                }
            }
            vm.readOnlyPrompt?.let { d ->
                PdfDialog(
                    onDismiss = { vm.answerReadOnly(null) }, title = stringResource(R.string.root_read_only_title),
                    confirm = stringResource(R.string.common_save_copy), onConfirm = { vm.answerReadOnly(true) },
                    dismiss = stringResource(R.string.root_discard), onDismissButton = { vm.answerReadOnly(false) },
                ) { Text(stringResource(R.string.root_read_only_body, d.name), color = c.text, fontSize = 14.sp) }
            }
            vm.linkPrompt?.let { url ->
                val shown = runCatching { android.net.Uri.parse(url).let { u -> "${u.scheme}://${u.host}${if (u.port > 0) ":${u.port}" else ""}" } }.getOrDefault(url)
                PdfDialog(onDismiss = { vm.answerLink(false) }, title = stringResource(R.string.root_open_link_title), confirm = stringResource(R.string.common_open), onConfirm = { vm.answerLink(true) }) {
                    Text(stringResource(R.string.root_open_link_body, shown), color = c.text, fontSize = 14.sp)
                }
            }
            // a form script's alert, as the form words it
            vm.scriptAlerts.firstOrNull()?.let { message ->
                PdfDialog(onDismiss = vm::dismissScriptAlert, title = null, confirm = stringResource(R.string.common_ok), onConfirm = vm::dismissScriptAlert, dismiss = null) {
                    Text(message, color = c.text, fontSize = 14.sp)
                }
            }
            vm.confirmDeleteAllBookmarks?.let { d ->
                PdfDialog(
                    onDismiss = { vm.confirmDeleteAllBookmarks = null }, title = stringResource(R.string.root_delete_bookmarks_title),
                    confirm = stringResource(R.string.root_delete_all), onConfirm = { vm.confirmDeleteAllBookmarks = null; vm.deleteAllBookmarks(d) }, destructive = true,
                ) { Text(stringResource(R.string.root_delete_bookmarks_body), color = c.text, fontSize = 14.sp) }
            }
            vm.readingModeBlocked?.let {
                PdfDialog(onDismiss = { vm.readingModeBlocked = null }, title = stringResource(R.string.root_reading_mode_title), confirm = stringResource(R.string.common_ok), onConfirm = { vm.readingModeBlocked = null }, dismiss = null) {
                    Text(stringResource(R.string.root_reading_mode_body), color = c.text, fontSize = 14.sp)
                }
            }
            vm.busy?.let { message ->
                PdfDialog(onDismiss = {}, title = null, confirm = null, dismiss = null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = c.accent, strokeWidth = 3.dp)
                        Spacer(Modifier.width(20.dp))
                        Text(message, color = c.text)
                    }
                }
            }
        }
    }
}

/** "Enter password": the file's name, a masked field with an eye, OK and Cancel; wrong turns it red. */
@Composable
private fun PasswordDialog(vm: AppViewModel, req: PasswordRequest, onCancel: () -> Unit) {
    val c = pdfColors
    var pw by remember(req) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(req) { runCatching { focus.requestFocus() } }
    // the sentence with the file's name in italics where its %1$s is
    val body = stringResource(R.string.root_password_body)
    PdfDialog(onDismiss = onCancel, title = stringResource(R.string.root_enter_password), confirm = stringResource(R.string.common_ok), onConfirm = { vm.answerPassword(pw) }) {
        Text(buildAnnotatedString {
            val at = body.indexOf("%1\$s")
            if (at < 0) {
                append(body)
            } else {
                append(body.substring(0, at))
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(req.file.name) }
                append(body.substring(at + "%1\$s".length))
            }
        }, color = c.text, fontSize = 14.sp)
        Spacer(Modifier.height(14.dp))
        PdfField(
            pw, { pw = it }, stringResource(R.string.common_password), error = req.wrong && pw.isEmpty(), password = true, focus = focus,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (pw.isNotEmpty()) vm.answerPassword(pw) }),
        )
    }
}

/** The open-source licences of what the app is built from. */
@Composable
private fun LicencesScreen(vm: AppViewModel) {
    val c = pdfColors
    val context = LocalContext.current
    androidx.activity.compose.BackHandler { vm.showLicences = false }
    // the full texts of the bundled notices, in the order of the entries below
    val texts = remember {
        listOf("LICENSE-lucide.txt", "OFL-Inter.txt", "OFL-DancingScript.txt", "LICENSE-foxit.txt", "LICENSE-adobe-cmaps.txt").map { name ->
            runCatching { context.assets.open("licences/$name").bufferedReader().readText() }.getOrDefault("")
        }
    }
    Column(Modifier.fillMaxSize().background(c.surface).safeTopPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { BarIcon(LucideIcons.ArrowLeft, stringResource(R.string.common_back), { vm.showLicences = false }) }
            Text(stringResource(R.string.home_licences), color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            @Composable
            fun entry(name: String, licence: String) {
                Text(name, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                Text(licence, color = c.textSecondary, fontSize = 13.sp)
            }
            entry(stringResource(R.string.root_licence_pdfcraft), stringResource(R.string.root_licence_pdfcraft_terms))
            entry("UniFFI", "MPL-2.0, Mozilla")
            entry("JNA", "Apache-2.0")
            entry("AndroidX, Jetpack Compose, Kotlin coroutines", "Apache-2.0")
            entry(stringResource(R.string.root_licence_lucide), "ISC, Lucide Contributors")
            entry(stringResource(R.string.root_licence_inter), "SIL Open Font License 1.1, The Inter Project Authors")
            entry(stringResource(R.string.root_licence_dancing_script), "SIL Open Font License 1.1, The Dancing Script Project Authors")
            entry(stringResource(R.string.root_licence_foxit), "BSD-3-Clause, Foxit Software Inc. and the PDFium Authors")
            entry(stringResource(R.string.root_licence_cmaps), "BSD-3-Clause, Adobe")
            entry(stringResource(R.string.root_licence_ocrs), stringResource(R.string.root_licence_ocrs_terms))
            entry(stringResource(R.string.root_licence_rust), stringResource(R.string.root_licence_rust_terms))
            for (licence in texts.filter { it.isNotBlank() }) {
                Spacer(Modifier.height(20.dp))
                Text(licence, color = c.textSecondary, fontSize = 11.sp)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
