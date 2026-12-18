package com.xnotes.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfWritePolicyTest {
    @Test fun onlyReadableUnsealedDocumentsWithoutPendingRecoveryCanBeWritten() {
        assertTrue(PdfWritePolicy.allows(false, false))
        for (sealed in listOf(true, null)) {
            for (pending in listOf(true, false, null)) {
                assertFalse(PdfWritePolicy.allows(sealed, pending))
            }
        }
        assertFalse(PdfWritePolicy.allows(false, true))
        assertFalse(PdfWritePolicy.allows(false, null))
    }
}
