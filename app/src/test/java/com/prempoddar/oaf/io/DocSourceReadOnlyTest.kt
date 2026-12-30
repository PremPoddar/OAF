package com.prempoddar.oaf.io

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DocSourceReadOnlyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun archiveEntriesCannotBeSavedOver() {
        val file = tmp.newFile("inside.txt").apply { writeText("original") }
        val source = DocSource.fromFile(file, readOnly = true)

        assertThat(source.readOnly).isTrue()
        assertThat(source.canWrite(context)).isFalse()
        var failed = false
        try {
            source.openOutput(context)
        } catch (e: IllegalStateException) {
            failed = true
        }
        assertThat(failed).isTrue()
        assertThat(file.readText()).isEqualTo("original")

        val normal = DocSource.fromFile(file)
        assertThat(normal.readOnly).isFalse()
        assertThat(normal.canWrite(context)).isTrue()
    }
}
