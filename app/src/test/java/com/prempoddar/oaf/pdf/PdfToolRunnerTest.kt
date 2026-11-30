package com.prempoddar.oaf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PdfToolRunnerTest {
    @Test fun output_names_follow_the_tool() {
        assertEquals("report_compressed.pdf", PdfToolRunner.outputName(PdfTool.Compress, "report.pdf"))
        assertEquals("report_unlocked.pdf", PdfToolRunner.outputName(PdfTool.Unprotect, "report.pdf"))
        assertEquals("report_protected.pdf", PdfToolRunner.outputName(PdfTool.Protect, "report.pdf"))
        assertEquals("report_watermarked.pdf", PdfToolRunner.outputName(PdfTool.Watermark, "report.pdf"))
        assertEquals("report_flattened.pdf", PdfToolRunner.outputName(PdfTool.Flatten, "report.pdf"))
    }

    @Test fun validate_rejects_bad_passwords_and_sizes() {
        assertNotNull(PdfToolRunner.validate(PdfTool.Protect, PdfToolOptions(newPassword = "short"), 100_000))
        assertNull(PdfToolRunner.validate(PdfTool.Protect, PdfToolOptions(newPassword = "longenough"), 100_000))
        assertNotNull(PdfToolRunner.validate(PdfTool.Compress, PdfToolOptions(targetBytes = 9_000), 100_000))
        assertNull(PdfToolRunner.validate(PdfTool.Compress, PdfToolOptions(targetBytes = 50_000), 100_000))
        assertNotNull(PdfToolRunner.validate(PdfTool.Watermark, PdfToolOptions(watermark = " "), 100_000))
        assertNull(PdfToolRunner.validate(PdfTool.Watermark, PdfToolOptions(watermark = "Draft"), 100_000))
    }
}
