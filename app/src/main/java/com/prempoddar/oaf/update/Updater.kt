package com.prempoddar.oaf.update

import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.prempoddar.oaf.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Finds newer releases on the project's website and hands them to Android's installer.
 *
 * One APK is published on GitHub, on the website and in the F-Droid repo, all signed with the
 * same key, so a single feed serves every install that no store manages.
 */
object Updater {
    const val MANIFEST = "https://prempoddar.is-a.dev/OAF/update.json"
    const val NOTES = "https://prempoddar.is-a.dev/OAF/changelog/"

    private const val DAY = 24L * 60 * 60 * 1000
    private const val PREFS = "update"

    /** Clients that install and update apps themselves; OAF stays out of their way. */
    private val STORES = setOf(
        "org.fdroid.fdroid", "org.fdroid.fdroid.privileged", "org.fdroid.basic",
        "com.looker.droidify", "com.machiav3lli.fdroid",
        "com.android.vending",
    )

    @Serializable
    internal data class Manifest(val versionCode: Int = 0, val versionName: String = "", val url: String = "", val size: Long = 0)

    data class Update(val versionCode: Int, val versionName: String, val url: String, val size: Long)

    data class Download(val id: Long, val file: File)

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The Persian fork build (applicationId suffix ".fa") is signed with its own key and
     * released separately, so upstream's feed can never update it: the package differs and
     * every offer would fail at install time. Such builds never poll or offer updates.
     */
    internal fun isForkPackage(packageName: String): Boolean = packageName.endsWith(".fa")

    fun updatesDisabled(context: Context): Boolean = isForkPackage(context.packageName)

    /** Whether an app store installed OAF and will update it (or this build must not self-update). */
    fun managedByStore(context: Context): Boolean {
        if (updatesDisabled(context)) return true
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                pm.getInstallerPackageName(context.packageName)
            }
        }.getOrNull()
        return isStore(installer)
    }

    /** Null (sideloaded with adb) is not a store. */
    internal fun isStore(installer: String?): Boolean = installer != null && installer in STORES

    fun installedCode(context: Context): Int =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt() }.getOrDefault(0)

    fun installedName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "—"

    /**
     * The manifest's newer release, or null when this copy is current. Throws when the check
     * fails, so callers can tell "nothing new" from "couldn't ask".
     */
    suspend fun check(context: Context): Update? = withContext(Dispatchers.IO) {
        if (updatesDisabled(context)) return@withContext null
        val body = http.newCall(Request.Builder().url(MANIFEST).build()).execute().use { r ->
            if (!r.isSuccessful) error(context.getString(R.string.core_update_website_answered, r.code))
            r.body?.string().orEmpty()
        }
        val m = parseManifest(body) ?: error(context.getString(R.string.core_update_file_not_readable))
        if (m.versionCode > installedCode(context)) Update(m.versionCode, m.versionName, m.url, m.size) else null
    }

    /** A manifest, or null when the body is not one we can trust. */
    internal fun parseManifest(body: String): Manifest? = runCatching { json.decodeFromString<Manifest>(body) }.getOrNull()
        ?.takeIf { it.versionCode > 0 && it.versionName.isNotBlank() && it.url.startsWith("https://") }

    /**
     * True when a daily check is due. The first call only starts the clock, so a fresh install
     * does not call home before the user has used it.
     */
    fun autoCheckDue(context: Context): Boolean {
        if (updatesDisabled(context)) return false
        val last = prefs(context).getLong("checked", 0)
        if (last == 0L) { markChecked(context); return false }
        return System.currentTimeMillis() - last >= DAY
    }

    fun markChecked(context: Context) {
        prefs(context).edit().putLong("checked", System.currentTimeMillis()).apply()
    }

    /**
     * A version name reduced to characters safe in a file name. The manifest is remote input:
     * a name like "../../x" must never steer the download (or the clean-up below) outside the
     * updates folder.
     */
    internal fun safeVersionName(versionName: String): String =
        versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.').ifBlank { "update" }

    /** Starts a download that carries on with the screen off. The file lands where FileProvider can share it. */
    fun download(context: Context, update: Update): Download {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error(context.getString(R.string.core_update_storage_unavailable))
        val updatesDir = File(dir, "updates")
        // Containment, checked on canonical paths, before anything is deleted or written.
        require(updatesDir.canonicalFile.parentFile == dir.canonicalFile) { "updates folder escapes downloads" }
        val file = File(updatesDir, "OAF-${safeVersionName(update.versionName)}.apk")
        require(file.canonicalFile.parentFile == updatesDir.canonicalFile) { "update file escapes updates folder" }
        updatesDir.listFiles()?.forEach { it.delete() }
        updatesDir.mkdirs()
        val request = DownloadManager.Request(Uri.parse(update.url))
            .setTitle("OAF ${update.versionName}")
            .setDescription(context.getString(R.string.core_update_downloading))
            .setMimeType("application/vnd.android.package-archive")
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "updates/${file.name}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverRoaming(false)
        return Download(context.getSystemService(DownloadManager::class.java).enqueue(request), file)
    }

    data class Progress(val done: Long = 0, val total: Long = 0, val status: Int = DownloadManager.STATUS_RUNNING)

    fun progress(context: Context, id: Long): Progress {
        val manager = context.getSystemService(DownloadManager::class.java)
        manager.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) return Progress(status = DownloadManager.STATUS_FAILED)
            return Progress(
                c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0),
                c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).coerceAtLeast(0),
                c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
            )
        }
    }

    fun cancel(context: Context, download: Download) {
        context.getSystemService(DownloadManager::class.java).remove(download.id)
        download.file.delete()
    }

    /** Null when the file is a newer OAF signed with the same key; otherwise what is wrong with it. */
    fun verify(context: Context, file: File, update: Update): String? {
        if (!file.exists() || file.length() == 0L) return context.getString(R.string.core_update_download_incomplete)
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: return context.getString(R.string.core_update_not_an_app)
        if (info.packageName != context.packageName) return context.getString(R.string.core_update_different_app)
        if (info.longVersionCode <= installedCode(context)) return context.getString(R.string.core_update_not_newer)
        val theirs = info.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        val mine = runCatching {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        }.getOrDefault(emptySet())
        if (theirs.isEmpty() || theirs != mine) return context.getString(R.string.core_update_different_key)
        return null
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
