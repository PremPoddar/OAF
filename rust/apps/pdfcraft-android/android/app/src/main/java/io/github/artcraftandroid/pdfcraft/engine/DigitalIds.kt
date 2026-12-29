package io.github.artcraftandroid.pdfcraft.engine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.artcraftandroid.pdfcraft.core.DigitalIdInfo
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** A digital ID the app keeps for signing: its file and what its certificate says. Times are seconds since 1970. */
data class DigitalId(
    val file: File,
    val name: String,
    val issuer: String,
    val email: String?,
    val validFrom: Long,
    val validTo: Long,
    val selfSigned: Boolean,
    val sha256: String,
) {
    fun expired(nowMs: Long = System.currentTimeMillis()) = nowMs / 1000 > validTo
    fun notYetValid(nowMs: Long = System.currentTimeMillis()) = nowMs / 1000 < validFrom
}

/**
 * The digital IDs (.p12 / .pfx files) the reader added or made, copied into the app's private
 * files with a small JSON list of their certificates. Their passwords are never kept: signing
 * asks for one each time.
 */
class DigitalIds(dir: File) {
    private val root = File(dir, "digital-ids").apply { mkdirs() }
    private val index = File(root, "ids.json")
    private val lock = Any()

    var all by mutableStateOf(load())
        private set

    /** Keep a copy of the ID file [source] (its certificate described by [info]); one with the same certificate is replaced. */
    fun add(source: File, info: DigitalIdInfo): DigitalId = synchronized(lock) {
        val target = File(root, fileKey(info.sha256) + ".p12")
        // replace by rename, never by truncating the ID already kept
        if (source.canonicalPath != target.canonicalPath) {
            val tmp = File(root, target.name + ".${System.nanoTime()}.part")
            try {
                source.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    check(tmp.renameTo(target)) { "could not keep the digital ID" }
                }
            } finally {
                tmp.delete()
            }
        }
        val id = DigitalId(target, info.name, info.issuer, info.email, info.validFrom, info.validTo, info.selfSigned, info.sha256)
        all = all.filter { it.sha256 != info.sha256 } + id
        save()
        id
    }

    fun remove(id: DigitalId) = synchronized(lock) {
        all = all.filter { it.sha256 != id.sha256 }
        save()
        id.file.delete()
    }

    private fun load(): List<DigitalId> = runCatching {
        if (!index.isFile) return@runCatching emptyList()
        val a = JSONArray(index.readText())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val file = File(root, o.optString("file"))
            if (!file.isFile) return@mapNotNull null
            DigitalId(
                file, o.optString("name"), o.optString("issuer"), o.optString("email").ifEmpty { null },
                o.optLong("validFrom"), o.optLong("validTo"), o.optBoolean("selfSigned"), o.optString("sha256"),
            )
        }
    }.getOrElse {
        // keep a corrupt index aside instead of overwriting it with an empty list on the next save
        runCatching {
            val backup = File(root, index.name + ".corrupt")
            if (index.isFile && index.length() > 0 && !backup.exists()) index.copyTo(backup)
        }
        emptyList()
    }

    private fun save() {
        val a = JSONArray()
        for (id in all) {
            a.put(
                JSONObject().put("file", id.file.name).put("name", id.name).put("issuer", id.issuer).put("email", id.email ?: "")
                    .put("validFrom", id.validFrom).put("validTo", id.validTo).put("selfSigned", id.selfSigned).put("sha256", id.sha256),
            )
        }
        writeAtomically(index, a.toString())
    }
}

/**
 * The signers' certificates the reader chose to trust (DER files in the app's private files): the
 * engine is given them at start, and a signature by one of them validates as trusted.
 */
class TrustedCertificates(dir: File) {
    private val root = File(dir, "trusted").apply { mkdirs() }

    /** Bumped on every change, for what shows whether a signer is trusted. */
    var version by mutableStateOf(0)
        private set

    fun files(): List<File> = root.listFiles { f -> f.isFile && f.extension == "cer" }.orEmpty().sortedBy { it.name }

    fun contains(sha256: String) = File(root, fileKey(sha256) + ".cer").isFile

    fun add(der: ByteArray, sha256: String) {
        val target = File(root, fileKey(sha256) + ".cer")
        val tmp = File(root, target.name + ".${System.nanoTime()}.part")
        try {
            tmp.writeBytes(der)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        } finally {
            tmp.delete()
        }
        version++
    }

    fun remove(sha256: String) {
        File(root, fileKey(sha256) + ".cer").delete()
        version++
    }
}

/** A certificate fingerprint (hex, any spacing) as a file name. */
private fun fileKey(sha256: String) = sha256.filter { it.isLetterOrDigit() }.lowercase().ifEmpty { "id" }

private fun writeAtomically(file: File, text: String) {
    runCatching {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
