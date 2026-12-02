package com.prempoddar.oaf.files

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.files.remote.FtpFs
import com.prempoddar.oaf.files.remote.Server
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** OAF's own FTP client against OAF's own server, as one phone would talk to another. */
class FtpClientTest {
    @get:Rule val tmp = TemporaryFolder()
    private var server: FtpServer? = null
    private var fs: FtpFs? = null

    @After fun tearDown() {
        runCatching { fs?.close() }
        server?.stop()
    }

    @Test fun uploadsAndReadsBack() {
        val root = tmp.newFolder("share")
        File(root, "notes.txt").writeText("from the other phone")
        val s = FtpServer(FtpServer.Config(root, port = 0, user = "oaf", password = "pw")).also { it.start() }
        server = s
        val client = FtpFs(Server("1", Server.Type.FTP, "here", "127.0.0.1", port = s.port, user = "oaf"), "pw").also { fs = it }

        client.write("/from-oaf.txt", "written by oaf".byteInputStream(), 14)
        assertThat(File(root, "from-oaf.txt").readText()).isEqualTo("written by oaf")
        assertThat(client.read("/notes.txt").use { it.readBytes().decodeToString() }).isEqualTo("from the other phone")
        assertThat(client.list("/").map { it.name }).containsExactly("from-oaf.txt", "notes.txt")
    }
}
