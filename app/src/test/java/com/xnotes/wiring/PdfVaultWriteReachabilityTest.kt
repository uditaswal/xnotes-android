package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfVaultWriteReachabilityTest {
    @Test fun pdfWritesAndRecoveryCheckVaultState() {
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!ready || !mayWrite(uri)) return false"))
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!mayWrite(uri)) false else replaceLocked"))
        assertTrue(Reachability.mentions("PdfExports.kt", "if (!mayWrite(uri)) return false"))
        assertTrue(Reachability.mentions("PdfExports.kt", "Never replay a plaintext PDF over it"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultFiles.isSealed(appContext.contentResolver, uri) != false"))
        assertTrue(Reachability.mentions("PdfExports.kt", "PdfWritePolicy.allows("))
    }
}
