package com.prempoddar.oaf

import android.content.Context
import com.prempoddar.oaf.data.AppLocale
import io.github.artcraftandroid.pdfcraft.PdfcraftApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** OAF's application: PdfCraft's engine is loaded once per process and shared with the viewer. */
class OafApp : PdfcraftApplication() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Things in the bin for more than 30 days are removed for good.
            runCatching { AppGraph.bin.expire(System.currentTimeMillis(), 30L * 86_400_000) }
            // Files other apps handed over are kept for a month.
            filesDir.resolve("received").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 30L * 86_400_000 }?.forEach { it.deleteRecursively() }
            cacheDir.resolve("open").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
        }
    }
}
