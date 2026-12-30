package com.prempoddar.oaf.ui.viewers

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.archive.ArchiveEntry
import com.prempoddar.oaf.archive.ArchiveType
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveStagingTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun selectedFilesAndFoldersAreStagedForCopying() {
        val archive = tmp.newFile("sample.zip")
        ZipOutputStream(archive.outputStream()).use { z ->
            for ((name, body) in listOf("folder/a.txt" to "A", "folder/sub/b.txt" to "B", "top.txt" to "T")) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry()
            }
        }
        val out = tmp.newFolder("staged")
        val entries = listOf(
            ArchiveEntry("folder/", 0, isDirectory = true, modified = null),
            ArchiveEntry("top.txt", 1, isDirectory = false, modified = null),
        )

        val staged = stageArchiveEntries(archive, ArchiveType.ZIP, entries, null, out)

        assertThat(staged.map { it.name }).containsExactly("folder", "top.txt")
        assertThat(File(out, "folder/a.txt").readText()).isEqualTo("A")
        assertThat(File(out, "folder/sub/b.txt").readText()).isEqualTo("B")
        assertThat(File(out, "top.txt").readText()).isEqualTo("T")
    }
}
