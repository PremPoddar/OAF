package com.prempoddar.oaf.pdf

import io.github.artcraftandroid.pdfcraft.ui.viewer.QuickTool
import io.github.artcraftandroid.pdfcraft.ui.viewer.availableQuickTools
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfCraftReadOnlyTest {
    @Test
    fun archivePreviewOnlyKeepsReadingAloud() {
        assertEquals(
            listOf(QuickTool.ReadAloud),
            availableQuickTools(QuickTool.entries.toList(), locked = true),
        )
    }

    @Test
    fun regularDocumentKeepsEveryTool() {
        val all = QuickTool.entries.toList()
        assertEquals(all, availableQuickTools(all, locked = false))
    }
}
