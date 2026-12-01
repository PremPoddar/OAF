package com.prempoddar.oaf.io

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class DocSourceTest {
    private val primary = File("/storage/emulated/0")
    private val documents = File(primary, "Documents")
    private val storage = File("/storage")

    @Test fun externalStorageIdsBecomeFiles() {
        assertThat(documentPath("primary:Download/Admit Card.pdf", primary, documents, storage))
            .isEqualTo(File("/storage/emulated/0/Download/Admit Card.pdf"))
        assertThat(documentPath("raw:/storage/emulated/0/Download/Admit Card.pdf", primary, documents, storage))
            .isEqualTo(File("/storage/emulated/0/Download/Admit Card.pdf"))
        assertThat(documentPath("home:notes.pdf", primary, documents, storage))
            .isEqualTo(File("/storage/emulated/0/Documents/notes.pdf"))
        assertThat(documentPath("1B0E-3A1F:Music/a.mp3", primary, documents, storage))
            .isEqualTo(File("/storage/1B0E-3A1F/Music/a.mp3"))
    }

    @Test fun unknownIdsStayContentUris() {
        assertThat(documentPath("80", primary, documents, storage)).isNull()
        assertThat(documentPath("", primary, documents, storage)).isNull()
    }
}
