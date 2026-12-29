package com.prempoddar.oaf.ui.viewers

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.R
import org.junit.Test

class CommonTest {
    @Test fun viewerFailuresGetPlainWords() {
        assertThat(viewerErrorReason("This file is empty (0 B)")).isEqualTo(R.string.viewer_error_empty_file)
        assertThat(viewerErrorReason("zip file is empty")).isEqualTo(R.string.viewer_error_empty_or_incomplete)
        assertThat(viewerErrorReason("the file is not a readable PDF: no readable page tree or cross-reference data was found"))
            .isEqualTo(R.string.viewer_error_not_readable_pdf)
        assertThat(viewerErrorReason("OAF doesn't know this kind of archive")).isEqualTo(R.string.viewer_error_unknown_archive)
        assertThat(viewerErrorReason("Source error")).isEqualTo(R.string.viewer_error_couldnt_read)
        assertThat(viewerErrorReason("java.io.FileNotFoundException: /x (No such file or directory)")).isEqualTo(R.string.viewer_error_not_found)
        assertThat(viewerErrorReason("weird library detail")).isEqualTo(R.string.viewer_error_couldnt_open)
    }
}
