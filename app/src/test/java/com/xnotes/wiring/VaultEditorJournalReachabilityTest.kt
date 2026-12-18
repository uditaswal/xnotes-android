package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultEditorJournalReachabilityTest {
    @Test fun editorChangesAndSuccessfulSavesReachTheJournal() {
        assertTrue(Reachability.mentions("Editor.kt", "VaultEditorJournals.changed(state.document, codec)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultEditorJournals.saved(doc, journalVersion)"))
        assertTrue(Reachability.mentions("VaultPdfOwners.kt", "VaultEditorJournals.retire(document)"))
        assertTrue(Reachability.mentions("VaultEditorJournals.kt", "state.vault.journal(previous"))
        assertTrue(Reachability.mentions("VaultEditorJournals.kt", "state.vault.discardJournal(published)"))
    }

    @Test fun recoveryRequiresAChoiceAndUsesThePrivateReader() {
        assertTrue(Reachability.mentions("VaultPdfRecoveryUi.kt", "action = PdfRecoveryAction.Editor(snapshot)"))
        assertTrue(Reachability.mentions("VaultPdfRecoveryUi.kt", "editor.recoverVaultEditor(selected.snapshot, generation, prompt.name)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfReader.restore(appContext, snapshot, generation)"))
        assertTrue(Reachability.mentions("VaultPdfReader.kt", "VaultPdfDocument.restore(context, snapshot, generation)"))
    }
}
