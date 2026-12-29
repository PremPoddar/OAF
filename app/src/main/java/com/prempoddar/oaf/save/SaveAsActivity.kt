package com.prempoddar.oaf.save

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.AppLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Save as…" in Android's open-with and share sheets: saves the file another app is offering
 * to a place the user picks. One file gets a save dialog with its name; several go into a folder.
 */
class SaveAsActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    private var incoming: List<Uri> = emptyList()

    private val saveOne = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { target ->
        if (target == null) finish() else copy(listOf(incoming.first() to target))
    }

    private val saveMany = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val dir = tree?.let { DocumentFile.fromTreeUri(this, it) }
        if (dir == null) { finish(); return@registerForActivityResult }
        val pairs = incoming.mapNotNull { src ->
            val name = nameOf(src)
            dir.createFile(contentResolver.getType(src) ?: "application/octet-stream", name)?.uri?.let { src to it }
        }
        copy(pairs)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        incoming = urisOf(intent)
        when {
            incoming.isEmpty() -> { Toast.makeText(this, R.string.sys_save_nothing, Toast.LENGTH_SHORT).show(); finish() }
            incoming.size == 1 -> saveOne.launch(nameOf(incoming.first()))
            else -> saveMany.launch(null)
        }
    }

    private fun urisOf(i: Intent): List<Uri> = when (i.action) {
        Intent.ACTION_SEND -> listOfNotNull(@Suppress("DEPRECATION") (i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri))
        Intent.ACTION_SEND_MULTIPLE -> @Suppress("DEPRECATION") i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        else -> listOfNotNull(i.data)
    }

    private fun nameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: getString(R.string.sys_fallback_file_name)

    private fun copy(pairs: List<Pair<Uri, Uri>>) {
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                pairs.count { (src, dst) ->
                    runCatching {
                        contentResolver.openInputStream(src)!!.use { i -> contentResolver.openOutputStream(dst, "w")!!.use { i.copyTo(it) } }
                    }.isSuccess
                }
            }
            val msg = when {
                saved == pairs.size && saved == 1 -> getString(R.string.sys_saved)
                saved == pairs.size -> resources.getQuantityString(R.plurals.sys_saved_files, saved, saved)
                saved == 0 -> getString(R.string.sys_couldnt_save)
                else -> getString(R.string.sys_saved_some, saved, pairs.size)
            }
            Toast.makeText(this@SaveAsActivity, msg, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
