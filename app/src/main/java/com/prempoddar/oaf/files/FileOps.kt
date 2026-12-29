package com.prempoddar.oaf.files

import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.SysText
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** File-manager operations on plain files. The only Android touch is SysText for error words. */
object FileOps {
    /**
     * A user-facing refusal. [message] is already in the app's language (see SysText);
     * [messageRes] (a string resource, 0 for none) with [messageArgs] lets a display site
     * that has a Context resolve the same words itself.
     */
    class Conflict(message: String, val messageRes: Int = 0, val messageArgs: List<Any> = emptyList()) : IOException(message)

    /** "name.txt", "name (2).txt", "name (3).txt" … the first that doesn't exist in [dir]. */
    fun freeName(dir: File, name: String): File {
        // Only a plain name may land in [dir]: a server/archive name like
        // "../../x" must never write outside it.
        val name = name.replace('\\', '/').substringAfterLast('/').trim()
            .takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "file"
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.').takeIf { it > 0 && !File(dir, name).isDirectory }
        val stem = if (dot != null) name.substring(0, dot) else name
        val ext = if (dot != null) name.substring(dot) else ""
        var n = 2
        while (f.exists()) f = File(dir, "$stem ($n)$ext").also { n++ }
        return f
    }

    fun copy(src: File, intoDir: File, onProgress: (Long) -> Unit = {}): File {
        val target = freeName(intoDir, src.name)
        if (src.isDirectory && intoDir.canonicalPath.startsWith(src.canonicalPath + File.separator) || intoDir.canonicalFile == src.canonicalFile) {
            throw Conflict(SysText.get(R.string.sys_folder_copy_into_itself, "A folder can't be copied into itself"), R.string.sys_folder_copy_into_itself)
        }
        var done = 0L
        try {
            src.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) || it == src }.forEach { f ->
                val rel = f.relativeTo(src).path
                val out = if (rel.isEmpty()) target else File(target, rel)
                if (f.isDirectory && !java.nio.file.Files.isSymbolicLink(f.toPath())) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    f.inputStream().use { i -> out.outputStream().use { o -> done += i.copyTo(o); onProgress(done) } }
                }
            }
        } catch (e: Exception) {
            // No half-copied tree left behind to be mistaken for the real thing.
            target.deleteRecursively()
            throw e
        }
        return target
    }

    fun move(src: File, intoDir: File): File {
        if (src.parentFile?.canonicalFile == intoDir.canonicalFile) return src
        val target = freeName(intoDir, src.name)
        if (src.renameTo(target)) return target
        // Different volumes: copy, then delete the original.
        copy(src, intoDir).let { copied ->
            if (copied != target && !copied.renameTo(target)) throw Conflict(SysText.get(R.string.sys_couldnt_rename, "Couldn't rename"), R.string.sys_couldnt_rename)
        }
        if (!src.deleteRecursively() && src.exists()) {
            throw Conflict(SysText.get(R.string.sys_remote_couldnt_delete, "Couldn't delete %1\$s", src.name), R.string.sys_remote_couldnt_delete, listOf(src.name))
        }
        return target
    }

    fun rename(f: File, newName: String): File {
        val clean = newName.trim()
        require(clean.isNotEmpty() && !clean.contains('/') && clean != "." && clean != "..") { SysText.get(R.string.sys_name_cant_be_used, "That name can't be used") }
        val target = File(f.parentFile, clean)
        if (target.exists() && !target.equals(f)) throw Conflict(SysText.get(R.string.sys_name_already_exists, "“%1\$s” already exists here", clean), R.string.sys_name_already_exists, listOf(clean))
        if (!f.renameTo(target)) throw Conflict(SysText.get(R.string.sys_couldnt_rename, "Couldn't rename"), R.string.sys_couldnt_rename)
        return target
    }

    /** Creates a ZIP of [items] (files or folders) at [out]. */
    fun zip(items: List<File>, out: File) {
        val tmp = File(out.parentFile, out.name + ".oaf-part-" + System.nanoTime())
        try {
        ZipOutputStream(tmp.outputStream().buffered()).use { zos ->
            items.forEach { root ->
                root.walkTopDown().forEach { f ->
                    val rel = (if (f == root) root.name else root.name + "/" + f.relativeTo(root).path).replace(File.separatorChar, '/')
                    if (f.isDirectory) {
                        zos.putNextEntry(ZipEntry("$rel/")); zos.closeEntry()
                    } else {
                        zos.putNextEntry(ZipEntry(rel).apply { time = f.lastModified() })
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }
        if (!tmp.renameTo(out)) { out.delete(); if (!tmp.renameTo(out)) throw IOException(out.name) }
        } finally { tmp.delete() }
    }

    /** Extracts into [dir]; entries trying to escape it ("zip slip") are refused. */
    fun unzip(zip: File, dir: File): List<File> {
        val root = dir.canonicalFile.also { it.mkdirs() }
        val made = ArrayList<File>()
        val seen = HashSet<String>()
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (seen.size > 10_000) throw Conflict(SysText.get(R.string.sys_archive_too_large, "This archive expands to more than %1\$d MB, so it wasn't extracted", 512), R.string.sys_archive_too_large, listOf(512))
                var out = safeChild(root, e.name)
                if (e.isDirectory) { seen += e.name; out.mkdirs() } else {
                    if (!seen.add(e.name)) out = freeName(out.parentFile ?: root, out.name)
                    out.parentFile?.mkdirs()
                    val tmp = File(out.parentFile, out.name + ".oaf-part-" + System.nanoTime())
                    try {
                        tmp.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zis.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > 512L * 1024 * 1024) throw Conflict(SysText.get(R.string.sys_archive_too_large, "This archive expands to more than %1\$d MB, so it wasn't extracted", 512), R.string.sys_archive_too_large, listOf(512))
                                o.write(buf, 0, n)
                            }
                        }
                        if (!tmp.renameTo(out)) { out.delete(); if (!tmp.renameTo(out)) throw IOException(out.name) }
                    } finally { tmp.delete() }
                    made += out
                }
            }
        }
        return made
    }

    fun safeChild(root: File, entryName: String): File {
        val out = File(root, entryName).canonicalFile
        if (out != root && !out.path.startsWith(root.path + File.separator)) throw Conflict(SysText.get(R.string.sys_unsafe_path_in_archive, "Unsafe path in archive: %1\$s", entryName), R.string.sys_unsafe_path_in_archive, listOf(entryName))
        return out
    }

    fun size(f: File): Long = if (f.isFile) f.length() else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun checkName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty() && !clean.contains('/') && clean != "." && clean != "..") { SysText.get(R.string.sys_name_cant_be_used, "That name can't be used") }
        return clean
    }

    fun newFolder(dir: File, name: String): File {
        val f = File(dir, checkName(name))
        if (f.exists()) throw Conflict(SysText.get(R.string.sys_name_already_exists, "“%1\$s” already exists here", f.name), R.string.sys_name_already_exists, listOf(f.name))
        if (!f.mkdirs()) throw Conflict(SysText.get(R.string.sys_couldnt_create_folder, "Couldn't create the folder"), R.string.sys_couldnt_create_folder)
        return f
    }

    fun newFile(dir: File, name: String): File {
        val f = File(dir, checkName(name))
        if (f.exists()) throw Conflict(SysText.get(R.string.sys_name_already_exists, "“%1\$s” already exists here", f.name), R.string.sys_name_already_exists, listOf(f.name))
        if (!f.createNewFile()) throw Conflict(SysText.get(R.string.sys_couldnt_create_file, "Couldn't create the file"), R.string.sys_couldnt_create_file)
        return f
    }

    /**
     * New names for [files] from [pattern]: `#` is the counter (### pads to three digits), `*` is
     * the original name. Extensions are kept.
     */
    fun batchNames(files: List<File>, pattern: String, start: Int): List<String> = files.mapIndexed { i, f ->
        val ext = if (f.isFile && f.name.lastIndexOf('.') > 0) f.name.substring(f.name.lastIndexOf('.')) else ""
        val stem = if (ext.isEmpty()) f.name else f.name.dropLast(ext.length)
        val withCounter = Regex("#+").replace(pattern) { m -> (start + i).toString().padStart(m.value.length, '0') }
        withCounter.replace("*", stem).trim() + ext
    }

    fun batchRename(files: List<File>, pattern: String, start: Int): List<File> {
        val names = batchNames(files, pattern, start)
        names.forEach { checkName(it) }
        if (names.toSet().size != names.size) throw Conflict(SysText.get(R.string.sys_batch_rename_pattern, "Add # to the pattern so every name is different"), R.string.sys_batch_rename_pattern)
        // Two passes so names can be swapped or shifted among the same files.
        val temp = files.map { f -> File(f.parentFile, ".oaf-rename-" + System.nanoTime() + "-" + f.name).also { if (!f.renameTo(it)) throw Conflict(SysText.get(R.string.sys_couldnt_rename_named, "Couldn't rename “%1\$s”", f.name), R.string.sys_couldnt_rename_named, listOf(f.name)) } }
        return temp.mapIndexed { i, t ->
            val target = File(t.parentFile, names[i]).let { if (it.exists()) freeName(t.parentFile!!, names[i]) else it }
            if (!t.renameTo(target)) throw Conflict(SysText.get(R.string.sys_couldnt_rename_to, "Couldn't rename to “%1\$s”", names[i]), R.string.sys_couldnt_rename_to, listOf(names[i]))
            target
        }
    }

    /** Hex digest of a file, for MD5, SHA-1 or SHA-256. */
    fun hash(f: File, algorithm: String): String {
        val md = java.security.MessageDigest.getInstance(algorithm)
        f.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(java.util.Locale.US, it) }
    }
}

/**
 * Deleted files go to a bin first: moved into [binDir] with a record of where they came from, so
 * they can be put back. Emptying the bin is the only permanent delete.
 */
class Bin(private val binDir: File) {
    data class Item(val id: String, val name: String, val originalPath: String, val deletedAt: Long, val size: Long)

    private val index = File(binDir, ".index")

    init { binDir.mkdirs() }

    @Synchronized fun items(): List<Item> = if (!index.exists()) emptyList() else index.readLines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 5) null else Item(p[0], unescape(p[1]), unescape(p[2]), p[3].toLongOrNull() ?: 0, p[4].toLongOrNull() ?: 0)
    }.filter { File(binDir, it.id).exists() }

    // Names and paths may hold tabs/newlines; escape them so one record stays one line.
    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")
    private fun unescape(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> { out.append('\t'); i += 2 }
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    else -> { out.append(s[i]); i++ }
                }
            } else { out.append(s[i]); i++ }
        }
        return out.toString()
    }

    @Synchronized fun delete(f: File, now: Long = System.currentTimeMillis()): Item {
        val id = "${now}_${(Math.random() * 1e9).toLong()}"
        val item = Item(id, f.name, f.absolutePath, now, FileOps.size(f))
        val target = File(binDir, id)
        if (!f.renameTo(target)) {
            f.copyRecursively(target, overwrite = true)
            if (!f.deleteRecursively() && f.exists()) {
                throw IOException(SysText.get(R.string.sys_remote_couldnt_delete, "Couldn't delete %1\$s", f.name))
            }
        }
        write(items() + item)
        return item
    }

    /** Puts an item back where it was (renamed if something new is there now). */
    @Synchronized fun restore(item: Item): File {
        val original = File(item.originalPath)
        original.parentFile?.mkdirs()
        val target = if (original.exists()) FileOps.freeName(original.parentFile!!, original.name) else original
        val stored = File(binDir, item.id)
        if (!stored.renameTo(target)) {
            stored.copyRecursively(target, overwrite = true)
            if (!stored.deleteRecursively() && stored.exists()) {
                throw IOException(SysText.get(R.string.sys_remote_couldnt_delete, "Couldn't delete %1\$s", item.name))
            }
        }
        write(items().filter { it.id != item.id })
        return target
    }

    /** True when it's really gone; a failed purge keeps its record so it can be retried. */
    @Synchronized fun purge(item: Item): Boolean {
        val stored = File(binDir, item.id)
        val gone = if (java.nio.file.Files.isSymbolicLink(stored.toPath())) stored.delete() else stored.deleteRecursively()
        if (!gone && stored.exists()) return false
        write(items().filter { it.id != item.id })
        return true
    }

    @Synchronized fun empty() = items().forEach { purge(it) }

    /** Items older than [maxAgeMs] are removed for good. */
    @Synchronized fun expire(now: Long, maxAgeMs: Long) = items().filter { now - it.deletedAt > maxAgeMs }.forEach { purge(it) }

    private fun write(list: List<Item>) {
        // Temp + rename: a crash mid-write must not lose every record.
        val tmp = File(binDir, ".index.part-" + System.nanoTime())
        try {
            tmp.writeText(list.joinToString("") { "${it.id}\t${escape(it.name)}\t${escape(it.originalPath)}\t${it.deletedAt}\t${it.size}\n" })
            if (!tmp.renameTo(index)) { index.delete(); if (!tmp.renameTo(index)) tmp.copyTo(index, overwrite = true) }
        } finally { tmp.delete() }
    }
}
