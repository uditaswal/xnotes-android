package com.xnotes.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfWritePolicyTest {
    @Test fun onlyReadableUnsealedDocumentsCanBeWrittenAsPdf() {
        assertTrue(PdfWritePolicy.allows(false))
        assertFalse(PdfWritePolicy.allows(true))
        assertFalse(PdfWritePolicy.allows(null))
    }
}
