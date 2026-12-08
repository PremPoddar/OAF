package com.prempoddar.oaf.pdf

import io.github.artcraftandroid.pdfcraft.PdfCompression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCompressionTest {
    @Test fun parses_kb_and_mb() {
        assertEquals(512_000L, PdfCompression.parseSize("500", kb = true))
        assertEquals(1_572_864L, PdfCompression.parseSize("1.5", kb = false))
    }

    @Test fun rejects_nonsense_and_out_of_range() {
        assertNull(PdfCompression.parseSize("", kb = true))
        assertNull(PdfCompression.parseSize("abc", kb = true))
        assertNull(PdfCompression.parseSize("0", kb = true))
        assertNull(PdfCompression.parseSize("-5", kb = true))
        assertFalse(PdfCompression.validTarget(9L * 1024, 20L * 1024))
        assertTrue(PdfCompression.validTarget(10L * 1024, 20L * 1024))
        assertFalse(PdfCompression.validTarget(20L * 1024, 20L * 1024))
        assertFalse(PdfCompression.validTarget(21L * 1024, 20L * 1024))
    }

    @Test fun attempts_run_from_best_to_smallest() {
        val attempts = PdfCompression.attempts()
        assertEquals(5, attempts.size)
        assertEquals(90, attempts.first().quality)
        assertEquals(20, attempts.last().quality)
        assertTrue(attempts.zipWithNext().all { (a, b) -> a.quality >= b.quality })
    }

    @Test fun presets_keep_more_detail_at_lower_compression() {
        assertEquals(40, PdfCompression.preset(0).quality)
        assertEquals(70, PdfCompression.preset(1).quality)
        assertEquals(90, PdfCompression.preset(2).quality)
        assertTrue(PdfCompression.preset(0).ppi < PdfCompression.preset(1).ppi)
        assertTrue(PdfCompression.preset(1).ppi < PdfCompression.preset(2).ppi)
    }
}
