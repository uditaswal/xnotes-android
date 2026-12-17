package com.xnotes.wiring

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A watermark's size is a percentage of the page, not points. Its two dialogs must say so, and
 * must accept the same range, or a user who types a point size gets a page-filling mark.
 */
class WatermarkSizeLabelTest {
    @Test fun createDialogUsesThePercentLabelAndRange() {
        assertTrue(Reachability.mentions("PdfPagesMarks.kt", "R.string.pdf_marks_watermark_size"))
        assertTrue(Reachability.mentions("PdfPagesMarks.kt", "it in 6.0..120.0"))
        assertFalse(Reachability.mentions("PdfPagesMarks.kt", "it in 6.0..300.0"))
    }

    @Test fun editDialogAgreesWithTheCreateDialog() {
        assertTrue(Reachability.mentions("PdfMarkEditDialog.kt", "R.string.pdf_marks_watermark_size"))
        assertTrue(Reachability.mentions("PdfMarkEditDialog.kt", "TEXT_WATERMARK) 120.0 else 72.0"))
    }
}
