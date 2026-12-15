package com.xnotes.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfRedactionTest {
    @Test fun aSaveOnlyAcknowledgesItsOwnRevisionAndDestination() {
        val doc = Document(dpi = 150)
        val first = PdfRedaction()
        doc.pdfRedaction = first
        val snapshot = doc.snapshot()
        assertTrue(first.needsRewrite(null))
        assertTrue(first.needsRewrite("original"))
        snapshot.pdfRedaction!!.saved("original")
        assertFalse(first.needsRewrite("original"))
        assertTrue(first.needsRewrite("copy"))

        val next = PdfRedaction()
        doc.pdfRedaction = next
        snapshot.pdfRedaction!!.saved("copy")
        assertTrue(next.needsRewrite("copy"))
        assertTrue(next.needsRewrite("original"))
    }
}
