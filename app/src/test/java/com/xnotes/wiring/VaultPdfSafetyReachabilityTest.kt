package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPdfSafetyReachabilityTest {
    @Test fun privateDocumentsStayOutOfOrdinaryCachesAndHandoffs() {
        assertTrue(Reachability.mentions("Editor.kt", "withDocumentAssets(state.document)"))
        assertTrue(Reachability.mentions("Editor.kt", "if (VaultPdfOwners.contains(doc)) return null"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "if (VaultPdfOwners.contains(state.document)) return"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "!VaultPdfOwners.contains(editor.state.document)"))
        assertTrue(Reachability.mentions("PdfFormSession.kt", "!VaultPdfOwners.contains(editor.state.document)"))
        assertTrue(Reachability.mentions("PdfSearchReplace.kt", "if (VaultPdfOwners.contains(doc)) return empty"))
    }

    @Test fun explicitLockWaitsForVisibleAndParkedSaves() {
        assertTrue(Reachability.mentions("VaultSecurity.kt", "editor.saveVaultPdfsBeforeLock()"))
        assertTrue(Reachability.mentions("Editor.kt", "app.tabsOrNull?.parkedVaultDocuments()"))
        assertTrue(Reachability.mentions("Editor.kt", "saveParkedVaultDocument(doc)"))
    }
}
