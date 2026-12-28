package com.prempoddar.oaf.ui.edit

import android.app.Application
import android.os.Environment
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EditorCommonTest {
    @Test fun savedLocationsUseFriendlyFolderNames() {
        val ext = Environment.getExternalStorageDirectory().path.trimEnd('/')
        assertThat(shownPath(File("/sdcard/Pictures/OAF"))).isEqualTo("Internal storage › Pictures › OAF")
        assertThat(shownPath(File("/storage/self/primary/Download"))).isEqualTo("Internal storage › Download")
        assertThat(shownPath(File("/storage/emulated/0/DCIM/Camera"))).isEqualTo("Internal storage › DCIM › Camera")
        assertThat(shownPath(File(ext, "Documents"))).isEqualTo("Internal storage › Documents")
        assertThat(shownPath(File(ext))).isEqualTo("Internal storage")
        assertThat(shownPath(null)).isEqualTo("OAF")
    }
}
