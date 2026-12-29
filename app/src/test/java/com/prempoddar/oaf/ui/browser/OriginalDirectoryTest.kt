package com.prempoddar.oaf.ui.browser

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OriginalDirectoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun oneFileOpensItsOwnFolder() {
        val home = tmp.newFolder("home")
        val file = File(home, "a.txt")
        assertThat(originalDirectory(listOf(file))).isEqualTo(home.absoluteFile)
    }

    @Test fun severalFilesOpenTheirNearestSharedParent() {
        val home = tmp.newFolder("home")
        val a = File(home, "Docs/a.txt")
        val b = File(home, "Docs/sub/b.txt")
        assertThat(originalDirectory(listOf(a, b))).isEqualTo(File(home, "Docs").absoluteFile)
        val c = File(home, "Pictures/c.jpg")
        assertThat(originalDirectory(listOf(a, b, c))).isEqualTo(home.absoluteFile)
    }

    @Test fun noFolderForAnEmptyList() {
        assertThat(originalDirectory(emptyList())).isNull()
    }
}
