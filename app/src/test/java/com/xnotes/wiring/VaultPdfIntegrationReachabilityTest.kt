package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPdfIntegrationReachabilityTest {
    @Test fun ordinaryPdfPathsCheckVaultPolicy() {
        assertTrue(Reachability.mentions("Editor.kt", "if (pdfNeedsRecovery(uri)) throw PdfUnreadable(null)"))
        assertTrue(Reachability.mentions("Editor.kt", "checkOrdinaryPdfSource(snapshot)"))
        assertTrue(Reachability.mentions("Editor.kt", "checkOrdinaryPdfSource(doc)"))
        assertTrue(Reachability.mentions("Editor.kt", "pdfNeedsRecovery(target)"))
        assertTrue(Reachability.mentions("Editor.kt", "pdfNeedsRecovery(srcUri)"))
    }
}
