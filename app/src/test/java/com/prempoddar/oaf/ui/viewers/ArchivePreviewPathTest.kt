package com.prempoddar.oaf.ui.viewers

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.archive.ArchiveEntry
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArchivePreviewPathTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun previewLandsUnderTheCacheAtTheEntryPath() {
        val cache = tmp.newFolder("preview")
        val entry = ArchiveEntry("docs/photo.jpg", 1200, isDirectory = false, modified = null)
        assertThat(archivePreviewPath(cache, entry)).isEqualTo(File(cache, "docs/photo.jpg"))
    }
}
