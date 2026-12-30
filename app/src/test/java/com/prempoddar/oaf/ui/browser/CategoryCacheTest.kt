package com.prempoddar.oaf.ui.browser

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CategoryCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun archivePreviewsAndStagingAreHiddenFromCategories() {
        val cache = tmp.newFolder("cache")
        assertThat(isArchiveCacheFile(File(cache, "archive/123/photo.jpg"), cache)).isTrue()
        assertThat(isArchiveCacheFile(File(cache, "archive/staging/123/1/app.apk"), cache)).isTrue()
        assertThat(isArchiveCacheFile(File(cache, "open/photo.jpg"), cache)).isFalse()
        assertThat(isArchiveCacheFile(File(tmp.root, "Pictures/photo.jpg"), cache)).isFalse()
        assertThat(isArchiveCacheFile(File(cache, "archive-other/photo.jpg"), cache)).isFalse()
    }
}
