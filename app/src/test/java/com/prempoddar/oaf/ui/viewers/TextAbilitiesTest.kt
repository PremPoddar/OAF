package com.prempoddar.oaf.ui.viewers

import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.format.FileKind
import org.junit.Test

class TextAbilitiesTest {
    @Test fun htmlAndMarkdownOfferAReaderAndEditing() {
        assertThat(textAbilities(FileKind.HTML, small = true)).isEqualTo(TextAbilities(reader = true, edit = true))
        assertThat(textAbilities(FileKind.MARKDOWN, small = true)).isEqualTo(TextAbilities(reader = true, edit = true))
        assertThat(textAbilities(FileKind.HTML, small = false)).isEqualTo(TextAbilities(reader = true))
    }

    @Test fun xmlHasFormattingButNoReader() {
        val xml = textAbilities(FileKind.XML, small = true)
        assertThat(xml.reader).isFalse()
        assertThat(xml.format).isTrue()
        assertThat(xml.edit).isTrue()
        assertThat(textAbilities(FileKind.XML, small = false)).isEqualTo(TextAbilities(format = true))
        assertThat(textAbilities(FileKind.JSON, small = true)).isEqualTo(TextAbilities(format = true, edit = true))
    }

    @Test fun plainTextOnlyOffersEditingWhenSmall() {
        assertThat(textAbilities(FileKind.TEXT, small = true)).isEqualTo(TextAbilities(edit = true))
        assertThat(textAbilities(FileKind.TEXT, small = false)).isEqualTo(TextAbilities())
    }
}
