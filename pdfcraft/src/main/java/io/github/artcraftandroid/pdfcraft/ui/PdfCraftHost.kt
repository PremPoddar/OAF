package io.github.artcraftandroid.pdfcraft.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.text
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * OAF's host for PdfCraft's viewer: the pickers the view model asks for and the work only an
 * activity can do (sharing a file, printing, saving a copy). The viewer itself is PdfCraft's.
 */
@Composable
fun PdfCraftHost(vm: AppViewModel, onClose: () -> Unit) {
    val context = LocalContext.current

    val pickSignature = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> vm.importSignatureImage(uri) }
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> vm.copyTo(uri) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> vm.addImage(uri) }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> vm.onPhotosPicked(uris) }
    val pickPagePhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> vm.onPagePhotosPicked(uris) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> vm.onScanPhoto(ok) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> vm.onMicPermission(granted) }
    // The view model asks for one kind of file at a time, so the picker that answers keeps the kind.
    var pickKind by remember { mutableStateOf(FilePickKind.Open) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> vm.onFilesPicked(pickKind, listOfNotNull(uri)) }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.onFilesPicked(pickKind, uris) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { vm.addLocalFolder(it) } }
    val pickScanFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> vm.onScanFolderPicked(uri) }

    LaunchedEffect(vm) {
        launch { for (i in vm.intents) startSafely(vm, context, i) }
        launch { for ((file, name) in vm.prints) print(vm, context, file, name) }
        launch { for (name in vm.saveCopyRequests) saveCopy.launch(name) }
        launch {
            for (kind in vm.filePicks) {
                pickKind = kind
                when (kind) {
                    FilePickKind.Combine, FilePickKind.Create -> pickMany.launch(arrayOf("application/pdf", "image/*", "text/plain") + OFFICE_TYPES)
                    FilePickKind.Insert, FilePickKind.Open -> pickOne.launch(arrayOf("application/pdf"))
                    // .p12 / .pfx: providers type them as PKCS #12, or not at all
                    FilePickKind.DigitalId -> pickOne.launch(arrayOf("application/x-pkcs12", "application/x-pkdfx", "application/octet-stream"))
                }
            }
        }
        launch { for (u in vm.imagePicks) pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        launch { for (u in vm.photoPicks) pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        launch { for (u in vm.pagePhotoPicks) pickPagePhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        launch {
            for (f in vm.cameraShots) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
                takePhoto.launch(uri)
            }
        }
        launch { for (u in vm.accessRequests) pickFolder.launch(documentsFolder()) }
        launch { for (u in vm.scanFolderRequests) pickScanFolder.launch(documentsFolder()) }
        launch { for (u in vm.micRequests) micPermission.launch(android.Manifest.permission.RECORD_AUDIO) }
    }

    PdfcraftTheme {
        AppRoot(
            vm,
            onBrowse = onClose,
            onPickSignatureImage = { pickSignature.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            empty = { },
            onClose = onClose,
        )
    }
}

/** Starts [intent], telling the reader when no app can take it. */
private fun startSafely(vm: AppViewModel, context: Context, intent: Intent) {
    try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        vm.tell(text(R.string.main_error_no_app))
    } catch (e: SecurityException) {
        vm.tell(text(R.string.main_error_not_allowed))
    }
}

/** Hands [file] to Android's print framework. An unlocked print copy (in print-private) is deleted afterwards. */
private fun print(vm: AppViewModel, context: Context, file: File, name: String) {
    val disposable = file.parentFile?.name == "print-private"
    val pm = context.getSystemService(PrintManager::class.java) ?: run {
        if (disposable) file.delete()
        return
    }
    val adapter = object : PrintDocumentAdapter() {
        override fun onFinish() {
            if (disposable) file.delete()
        }
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            callback.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
        }

        override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
            try {
                file.inputStream().use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }
    }
    runCatching { pm.print(name, adapter, null) }.onFailure {
        if (disposable) file.delete()
        vm.tell(text(R.string.main_error_print_not_allowed))
    }
}

/** Where the folder picker opens: Documents, where PDFs usually are. */
private fun documentsFolder(): android.net.Uri =
    android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

/**
 * Office documents Create PDF and Combine accept: Word, Excel and PowerPoint (the engine converts
 * the current formats; the older binary ones are offered so it can say to resave them), and RTF.
 */
private val OFFICE_TYPES = arrayOf(
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
    "application/rtf", "text/rtf",
)
