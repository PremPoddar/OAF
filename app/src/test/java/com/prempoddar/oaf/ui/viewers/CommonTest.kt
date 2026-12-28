package com.prempoddar.oaf.ui.viewers

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CommonTest {
    @Test fun viewerFailuresGetPlainWords() {
        assertThat(viewerErrorReason("This file is empty (0 B)")).isEqualTo("This file is empty (0 B)")
        assertThat(viewerErrorReason("zip file is empty")).isEqualTo("This file is empty or incomplete.")
        assertThat(viewerErrorReason("the file is not a readable PDF: no readable page tree or cross-reference data was found"))
            .isEqualTo("This file isn't a readable PDF. It may be damaged.")
        assertThat(viewerErrorReason("OAF doesn't know this kind of archive")).isEqualTo("OAF doesn't know this kind of archive.")
        assertThat(viewerErrorReason("Source error")).isEqualTo("OAF couldn't read this file.")
        assertThat(viewerErrorReason("java.io.FileNotFoundException: /x (No such file or directory)")).isEqualTo("This file couldn't be found.")
        assertThat(viewerErrorReason("weird library detail")).isEqualTo("OAF couldn't open this file.")
    }
}
