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

    @Test fun vaultOwnersGuardEditorLifetimeAndOrdinaryPersistence() {
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfOwners.renderer(state.document)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfOwners.release(previousVault)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfOwners.contains(owner)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfOwners.contains(parked.document)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfOwners.contains(state.document)"))
        assertTrue(Reachability.mentions("OpenTabs.kt", "VaultPdfOwners.contains(parked.document)"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "editor.suspendRevokedVaultPdf()"))
        assertTrue(Reachability.mentions("PdfiumDocument.kt", "afterClose?.invoke()"))
    }

    @Test fun privateDecoderIsGatedAndTransfersOwnership() {
        assertTrue(Reachability.mentions("Editor.kt", "if (!ask || !VaultPdfReader.editorReady())"))
        assertTrue(Reachability.mentions("Editor.kt", "return@locked VaultPdfReader.read("))
        assertTrue(Reachability.mentions("Editor.kt", "pendingVault.getAndSet(null)?.let(VaultPdfOwners::release)"))
        assertTrue(Reachability.mentions("VaultPdfReader.kt", "VaultPdfOwners.attach(document, vault)"))
        assertTrue(Reachability.mentions("VaultPdfReader.kt", "if (!transferred) vault.close()"))
    }
}
