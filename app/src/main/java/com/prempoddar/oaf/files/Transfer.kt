package com.prempoddar.oaf.files

import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.SysText
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

enum class ClipMode { COPY, CUT }

/** Files waiting to be pasted. */
data class Clip(val mode: ClipMode, val files: List<File>)

/**
 * Pastes a [Clip] into a folder: copies or moves every item, reports progress in bytes, and asks
 * what to do when a name is already taken. Cancelling the coroutine stops between blocks.
 */
class Transfer(
    /** Called for a name that's taken; returns the choice and whether it applies to the rest. */
    private val ask: suspend (existing: File) -> Pair<Resolution, Boolean>,
    /** Gets rid of an item being replaced; the app sends it to the bin. */
    private val discard: (File) -> Unit,
) {
    enum class Resolution { REPLACE, SKIP, KEEP_BOTH }
    data class Progress(val done: Long, val total: Long, val current: String)

    suspend fun run(clip: Clip, into: File, onProgress: (Progress) -> Unit): List<File> {
        val dest = into.canonicalFile
        clip.files.forEach { src ->
            val c = src.canonicalFile
            if (c.isDirectory && (dest == c || dest.path.startsWith(c.path + File.separator))) {
                throw FileOps.Conflict(SysText.get(R.string.sys_cant_go_inside_itself, "“%1\$s” can't go inside itself", src.name), R.string.sys_cant_go_inside_itself, listOf(src.name))
            }
        }
        val total = clip.files.sumOf { FileOps.size(it) }
        var done = 0L
        var always: Resolution? = null
        val made = ArrayList<File>()
        for (src in clip.files) {
            currentCoroutineContext().ensureActive()
            val samePlace = src.parentFile?.canonicalFile == dest
            if (samePlace && clip.mode == ClipMode.CUT) continue
            var target = File(dest, src.name)
            var replace = false
            if (samePlace) {
                target = FileOps.freeName(dest, src.name)
            } else if (target.exists()) {
                val choice = always ?: ask(target).let { (r, all) -> if (all) always = r; r }
                when (choice) {
                    Resolution.SKIP -> { done += FileOps.size(src); onProgress(Progress(done, total, src.name)); continue }
                    Resolution.KEEP_BOTH -> target = FileOps.freeName(dest, src.name)
                    // The old item is only discarded once its replacement is complete.
                    Resolution.REPLACE -> replace = true
                }
            }
            currentCoroutineContext().ensureActive()
            if (!replace && clip.mode == ClipMode.CUT && src.renameTo(target)) {
                done += FileOps.size(target)
                onProgress(Progress(done, total, src.name))
            } else {
                // Copy (or rename) into a staging name first, then swap it into place:
                // a failed/cancelled copy leaves both source and old target untouched.
                val staging = FileOps.freeName(dest, ".oaf-part-" + System.nanoTime() + "-" + src.name)
                try {
                    if (!(clip.mode == ClipMode.CUT && src.renameTo(staging))) {
                        copyTree(src, staging) { n -> done += n; onProgress(Progress(done, total, src.name)) }
                    } else {
                        done += FileOps.size(staging)
                        onProgress(Progress(done, total, src.name))
                    }
                    currentCoroutineContext().ensureActive()
                    if (replace && target.exists()) discard(target)
                    if (!staging.renameTo(target)) {
                        throw FileOps.Conflict(SysText.get(R.string.sys_couldnt_rename, "Couldn't rename"), R.string.sys_couldnt_rename)
                    }
                } catch (e: Exception) {
                    // Put a renamed-away source back; drop a partial copy.
                    if (clip.mode == ClipMode.CUT && !src.exists() && staging.exists()) staging.renameTo(src)
                    else staging.deleteRecursively()
                    throw e
                }
                if (clip.mode == ClipMode.CUT && src.exists()) {
                    if (!src.deleteRecursively() && src.exists()) {
                        throw FileOps.Conflict(
                            SysText.get(R.string.sys_remote_couldnt_delete, "Couldn't delete %1\$s", src.name),
                            R.string.sys_remote_couldnt_delete, listOf(src.name),
                        )
                    }
                }
            }
            made += target
        }
        onProgress(Progress(total, total, ""))
        return made
    }

    private suspend fun copyTree(src: File, target: File, onBytes: (Long) -> Unit) {
        for (f in src.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) || it == src }) {
            currentCoroutineContext().ensureActive()
            val rel = f.relativeTo(src).path
            val out = if (rel.isEmpty()) target else File(target, rel)
            if (f.isDirectory && !java.nio.file.Files.isSymbolicLink(f.toPath())) { out.mkdirs(); continue }
            out.parentFile?.mkdirs()
            f.inputStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        onBytes(n.toLong())
                    }
                }
            }
            out.setLastModified(f.lastModified())
        }
    }

    private companion object {
        const val BUFFER = 256 * 1024
    }
}
