package com.xnotes.core.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingDocumentPolicyTest {
    @Test fun protectedDestinationsRejectPlaintext() {
        assertFalse(IncomingDocumentPolicy.allows(false, true, true, false))
        assertFalse(IncomingDocumentPolicy.allows(false, false, true, true))
        assertFalse(IncomingDocumentPolicy.allows(false, null, false, true))
        assertTrue(IncomingDocumentPolicy.allows(true, true, true, true))
        assertTrue(IncomingDocumentPolicy.allows(false, false, true, false))
    }

    @Test fun unreadableLocalPolicyNeverPermitsAWrite() {
        assertFalse(IncomingDocumentPolicy.allows(true, null, false, null))
        assertFalse(IncomingDocumentPolicy.allows(true, null, true, false))
    }
}
