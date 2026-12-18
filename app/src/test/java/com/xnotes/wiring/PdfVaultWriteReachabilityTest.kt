package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfVaultWriteReachabilityTest {
    @Test fun pdfWritesAndRecoveryCheckVaultState() {
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!ready || !mayWrite(uri)) return false"))
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!mayWriteLocked(uri)) false else replaceLocked"))
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!mayWriteLocked(uri)) return false"))
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!mayWriteLocked(entry.uri)) return@locked"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultFiles.isSealed(appContext.contentResolver, uri)"))
        assertTrue(Reachability.mentions("PdfExports.kt", "PdfWritePolicy.allows("))
    }
}
