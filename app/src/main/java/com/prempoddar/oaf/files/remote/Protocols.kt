package com.prempoddar.oaf.files.remote

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import com.prempoddar.oaf.R
import com.prempoddar.oaf.data.SysText
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** A name a server sent, made safe to use as a local file name: no folders, no "..". */
internal fun safeRemoteName(name: String): String =
    name.replace('\\', '/').substringAfterLast('/').replace(Regex("[\r\n\u0000]"), "_").trim()
        .takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "_"

internal fun alreadyExists(path: String) = IOException(
    SysText.get(R.string.sys_remote_already_exists, "“%1\$s” already exists on the server", RemotePath.name(path)),
)

/** Sibling temp path for write-then-rename uploads. */
internal fun tempPath(path: String) = RemotePath.normal(path) + ".oaf-part-" + System.nanoTime()

// ---------------------------------------------------------------- FTP / FTPS

internal class FtpFs(server: Server, password: String) : RemoteFs {
    private val c: FTPClient = if (server.secure) FTPSClient(false).apply { setEndpointCheckingEnabled(true) } else FTPClient()

    init {
        c.connectTimeout = 15_000
        c.controlEncoding = "UTF-8"
        c.connect(server.host, server.port)
        if (!FTPReply.isPositiveCompletion(c.replyCode)) { c.disconnect(); throw IOException(SysText.get(R.string.sys_ftp_server_refused, "The FTP server refused the connection")) }
        val user = server.user.ifEmpty { "anonymous" }
        if (!c.login(user, if (server.user.isEmpty()) "oaf@" else password)) { c.disconnect(); throw IOException(SysText.get(R.string.sys_ftp_login_refused, "Login refused (530)")) }
        (c as? FTPSClient)?.let {
            // Data must actually be encrypted; if the server refuses, don't continue in clear.
            it.execPBSZ(0)
            val pbszOk = FTPReply.isPositiveCompletion(it.replyCode)
            if (pbszOk) it.execPROT("P")
            if (!pbszOk || !FTPReply.isPositiveCompletion(it.replyCode)) { c.disconnect(); throw IOException(SysText.get(R.string.sys_ftp_server_refused, "The FTP server refused the connection")) }
        }
        c.enterLocalPassiveMode()
        c.setFileType(FTP.BINARY_FILE_TYPE)
        c.soTimeout = 30_000
    }

    @Synchronized override fun list(path: String) = c.listFiles(RemotePath.normal(path))
        .filter { it.name != "." && it.name != ".." }
        .map { RemoteEntry(safeRemoteName(it.name), RemotePath.join(path, it.name), it.isDirectory, it.size, it.timestamp?.timeInMillis ?: 0) }

    @Synchronized override fun read(path: String): InputStream {
        val s = c.retrieveFileStream(RemotePath.normal(path)) ?: throw IOException(SysText.get(R.string.sys_remote_couldnt_read_detail, "Couldn't read %1\$s (%2\$s)", RemotePath.name(path), c.replyString.trim()))
        // The transfer only finishes once the server confirms it, after the stream is closed.
        return object : FilterInputStream(s) { override fun close() { super.close(); synchronized(this@FtpFs) { c.completePendingCommand() } } }
    }

    private fun exists(path: String): Boolean = runCatching { c.listFiles(RemotePath.normal(path)).isNotEmpty() }.getOrDefault(false)

    @Synchronized override fun write(path: String, input: InputStream, size: Long) {
        val target = RemotePath.normal(path)
        if (exists(target)) throw alreadyExists(target)
        val tmp = tempPath(target)
        try {
            if (!c.storeFile(tmp, input)) throw IOException(SysText.get(R.string.sys_remote_couldnt_save_detail, "Couldn't save %1\$s (%2\$s)", RemotePath.name(path), c.replyString.trim()))
            if (!c.rename(tmp, target)) throw IOException(SysText.get(R.string.sys_remote_couldnt_save_detail, "Couldn't save %1\$s (%2\$s)", RemotePath.name(path), c.replyString.trim()))
        } catch (e: Exception) {
            runCatching { c.deleteFile(tmp) }
            throw e
        }
    }

    @Synchronized override fun delete(entry: RemoteEntry) {
        if (entry.dir) {
            list(entry.path).forEach { delete(it) }
            if (!c.removeDirectory(entry.path)) throw IOException(SysText.get(R.string.sys_remote_couldnt_delete, "Couldn't delete %1\$s", entry.name))
        } else if (!c.deleteFile(entry.path)) throw IOException(SysText.get(R.string.sys_remote_couldnt_delete, "Couldn't delete %1\$s", entry.name))
    }

    @Synchronized override fun rename(from: String, to: String) {
        if (exists(to)) throw alreadyExists(to)
        if (!c.rename(RemotePath.normal(from), RemotePath.normal(to))) throw IOException(SysText.get(R.string.sys_couldnt_rename, "Couldn't rename"))
    }
    @Synchronized override fun mkdir(path: String) { if (!c.makeDirectory(RemotePath.normal(path))) throw IOException(SysText.get(R.string.sys_remote_couldnt_make_folder, "Couldn't make the folder")) }
    override fun close() { runCatching { c.logout() }; runCatching { c.disconnect() } }
}

// ---------------------------------------------------------------- SFTP

internal class SftpFs(server: Server, password: String, knownHosts: java.io.File) : RemoteFs {
    private val jsch = JSch().apply {
        knownHosts.parentFile?.mkdirs(); if (!knownHosts.exists()) knownHosts.createNewFile()
        setKnownHosts(knownHosts.path)
    }
    private val session = jsch.getSession(server.user, server.host, server.port).apply {
        if (password.isNotEmpty()) setPassword(password)
        // Trust a server the first time, then insist it's the same one (as ssh does).
        setConfig("StrictHostKeyChecking", "accept-new")
        setConfig("PreferredAuthentications", "password,keyboard-interactive")
        connect(15_000)
    }
    private val ch = (session.openChannel("sftp") as ChannelSftp).apply { connect(15_000) }

    init {
        // Trust-on-first-use is recorded: keep the fingerprint that was trusted
        // (accept-new in known_hosts already refuses a changed key later).
        runCatching {
            val fp = session.hostKey?.getFingerPrint(jsch) ?: return@runCatching
            val record = java.io.File(knownHosts.parentFile, "hostkey-fingerprints.txt")
            val line = server.host + ":" + server.port + " " + fp
            val existing = if (record.exists()) record.readLines() else emptyList()
            if (line !in existing) record.appendText(line + "\n")
        }
    }

    @Synchronized override fun list(path: String): List<RemoteEntry> {
        val out = ArrayList<RemoteEntry>()
        ch.ls(RemotePath.normal(path)) { e ->
            if (e.filename != "." && e.filename != "..") out += RemoteEntry(safeRemoteName(e.filename), RemotePath.join(path, e.filename), e.attrs.isDir, e.attrs.size, e.attrs.mTime * 1000L)
            ChannelSftp.LsEntrySelector.CONTINUE
        }
        return out
    }

    @Synchronized override fun read(path: String): InputStream = ch.get(RemotePath.normal(path))

    private fun exists(path: String): Boolean = runCatching { ch.stat(RemotePath.normal(path)) }.isSuccess

    @Synchronized override fun write(path: String, input: InputStream, size: Long) {
        val target = RemotePath.normal(path)
        if (exists(target)) throw alreadyExists(target)
        val tmp = tempPath(target)
        try {
            ch.put(input, tmp)
            ch.rename(tmp, target)
        } catch (e: Exception) {
            runCatching { ch.rm(tmp) }
            throw e
        }
    }

    @Synchronized override fun delete(entry: RemoteEntry) {
        if (entry.dir) { list(entry.path).forEach { delete(it) }; ch.rmdir(entry.path) } else ch.rm(entry.path)
    }

    @Synchronized override fun rename(from: String, to: String) {
        if (exists(to)) throw alreadyExists(to)
        ch.rename(RemotePath.normal(from), RemotePath.normal(to))
    }
    @Synchronized override fun mkdir(path: String) = ch.mkdir(RemotePath.normal(path))
    override fun close() { runCatching { ch.disconnect() }; runCatching { session.disconnect() } }
}

// ---------------------------------------------------------------- SMB

internal class SmbFs(server: Server, password: String) : RemoteFs {
    private val client = SMBClient()
    private val conn = client.connect(server.host, server.port)
    private val session = conn.authenticate(
        if (server.user.isEmpty()) AuthenticationContext.anonymous()
        else {
            // "DOMAIN\user" or "user@domain" both work.
            val (domain, name) = when {
                '\\' in server.user -> server.user.substringBefore('\\') to server.user.substringAfter('\\')
                '@' in server.user -> server.user.substringAfter('@') to server.user.substringBefore('@')
                else -> null to server.user
            }
            AuthenticationContext(name, password.toCharArray(), domain)
        },
    )
    /** The share is the first part of every path: "/Media/Films" is Films in the Media share. */
    private val shareName = RemotePath.normal(server.path).split('/').getOrNull(1)?.takeIf { it.isNotEmpty() }
        ?: throw IOException(SysText.get(R.string.sys_smb_share_name_hint, "Add the shared folder's name to the path, like /Media (bad_network_name)"))
    private val share = session.connectShare(shareName) as DiskShare

    /** The path inside the share, in SMB's backslash form. */
    private fun inShare(path: String): String {
        val parts = RemotePath.normal(path).split('/').drop(2)
        return parts.joinToString("\\")
    }

    @Synchronized override fun list(path: String) = share.list(inShare(path))
        .filter { it.fileName != "." && it.fileName != ".." }
        .map {
            val dir = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
            RemoteEntry(safeRemoteName(it.fileName), RemotePath.join(path, it.fileName), dir, it.endOfFile, it.lastWriteTime.toEpochMillis())
        }

    @Synchronized override fun read(path: String): InputStream {
        val f = share.openFile(inShare(path), EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
        return object : FilterInputStream(f.inputStream) { override fun close() { super.close(); f.close() } }
    }

    @Synchronized override fun write(path: String, input: InputStream, size: Long) {
        val target = RemotePath.normal(path)
        if (share.fileExists(inShare(target)) || share.folderExists(inShare(target))) throw alreadyExists(target)
        val tmp = tempPath(target)
        try {
            share.openFile(inShare(tmp), EnumSet.of(AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null).use { f ->
                f.outputStream.use { input.copyTo(it) }
            }
            share.openFile(inShare(tmp), EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
                .use { it.rename(inShare(target), false) }
        } catch (e: Exception) {
            runCatching { share.rm(inShare(tmp)) }
            throw e
        }
    }

    @Synchronized override fun delete(entry: RemoteEntry) { if (entry.dir) share.rmdir(inShare(entry.path), true) else share.rm(inShare(entry.path)) }

    @Synchronized override fun rename(from: String, to: String) {
        val dir = share.folderExists(inShare(from))
        val access = EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE)
        val e = if (dir) share.openDirectory(inShare(from), access, null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
        else share.openFile(inShare(from), access, null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
        e.use { it.rename(inShare(to), false) }
    }

    @Synchronized override fun mkdir(path: String) = share.mkdir(inShare(path))
    override fun close() { runCatching { share.close() }; runCatching { session.close() }; runCatching { conn.close() }; runCatching { client.close() } }
}

// ---------------------------------------------------------------- WebDAV

internal class WebDavFs(private val server: Server, password: String) : RemoteFs {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val auth = if (server.user.isEmpty()) null else Credentials.basic(server.user, password)
    private val base = (if (server.secure) "https" else "http") + "://" + server.host +
        (if ((server.secure && server.port == 443) || (!server.secure && server.port == 80)) "" else ":${server.port}")

    private fun url(path: String) = base + RemotePath.normal(path).split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun call(b: Request.Builder): okhttp3.Response {
        auth?.let { b.header("Authorization", it) }
        val r = http.newCall(b.build()).execute()
        if (!r.isSuccessful) { r.close(); throw IOException(SysText.get(R.string.sys_webdav_server_said, "The server said %1\$d %2\$s", r.code, r.message)) }
        return r
    }

    override fun list(path: String): List<RemoteEntry> {
        val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""
        val xml = call(Request.Builder().url(url(path).trimEnd('/') + "/").method("PROPFIND", body.toRequestBody("application/xml".toMediaType())).header("Depth", "1")).use { r ->
            // A listing is capped: a hostile server must not stream endless XML.
            val input = r.body!!.byteStream()
            val bytes = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (bytes.size() + n > 8 * 1024 * 1024) throw IOException(SysText.get(R.string.sys_remote_something_wrong, "Something went wrong talking to the server."))
                bytes.write(buf, 0, n)
            }
            bytes.toString("UTF-8")
        }
        return WebDav.parse(xml, RemotePath.normal(path))
    }

    override fun read(path: String): InputStream {
        val r = call(Request.Builder().url(url(path)).get())
        return object : FilterInputStream(r.body!!.byteStream()) { override fun close() { super.close(); r.close() } }
    }

    private fun exists(path: String): Boolean {
        val b = Request.Builder().url(url(path)).head()
        auth?.let { b.header("Authorization", it) }
        return http.newCall(b.build()).execute().use { it.isSuccessful }
    }

    override fun write(path: String, input: InputStream, size: Long) {
        val target = RemotePath.normal(path)
        if (exists(target)) throw alreadyExists(target)
        val tmp = tempPath(target)
        try {
            val body = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = size
                override fun writeTo(sink: BufferedSink) { input.source().use { sink.writeAll(it) } }
            }
            call(Request.Builder().url(url(tmp)).put(body)).close()
            call(Request.Builder().url(url(tmp)).method("MOVE", null).header("Destination", url(target)).header("Overwrite", "F")).close()
        } catch (e: Exception) {
            runCatching { call(Request.Builder().url(url(tmp)).delete()).close() }
            throw e
        }
    }

    override fun delete(entry: RemoteEntry) = call(Request.Builder().url(url(entry.path)).delete()).close()
    override fun rename(from: String, to: String) = call(Request.Builder().url(url(from)).method("MOVE", null).header("Destination", url(to)).header("Overwrite", "F")).close()
    override fun mkdir(path: String) = call(Request.Builder().url(url(path)).method("MKCOL", null)).close()
    override fun close() { http.connectionPool.evictAll() }
}

/** Reading a WebDAV folder listing (a PROPFIND "multistatus"). */
object WebDav {
    fun parse(xml: String, dir: String): List<RemoteEntry> {
        val f = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // No DOCTYPE/entities: a listing must not read local files (XXE) or expand.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val doc = f.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(xml)))
        val dav = "DAV:"
        val here = RemotePath.normal(dir)
        val responses = doc.getElementsByTagNameNS(dav, "response")
        val out = ArrayList<RemoteEntry>()
        for (i in 0 until minOf(responses.length, 5_000)) {
            val r = responses.item(i) as org.w3c.dom.Element
            fun text(name: String) = r.getElementsByTagNameNS(dav, name).item(0)?.textContent?.trim()
            val href = text("href") ?: continue
            // hrefs may be full URLs or paths, and are percent-encoded.
            val rawPath = runCatching { java.net.URI(href).rawPath }.getOrNull() ?: href
            val path = RemotePath.normal(java.net.URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8"))
            if (path == here) continue
            // Depth-1 children only: a listing must not point elsewhere on the server.
            if (here != "/" && !path.startsWith("$here/")) continue
            val isDir = r.getElementsByTagNameNS(dav, "collection").length > 0
            val modified = text("getlastmodified")?.let { runCatching { java.time.ZonedDateTime.parse(it, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() } ?: 0L
            out += RemoteEntry(safeRemoteName(RemotePath.name(path)), path, isDir, text("getcontentlength")?.toLongOrNull() ?: 0L, modified)
        }
        return out
    }
}
