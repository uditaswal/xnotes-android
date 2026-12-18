package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPdfRecoveryReachabilityTest {
    @Test fun recoveryMenuAndHostAreConnected() {
        assertTrue(Reachability.mentions("VaultActions.kt", "VaultPdfRecoveryMenu(editor, entry, onDismiss)"))
        assertTrue(Reachability.mentions("VaultPdfRecoveryUi.kt", "VaultPrompt.RecoverPdf(root, entry.documentUri, entry.name)"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "VaultPdfRecoveryDialog(owner, visiblePrompt)"))
        assertTrue(Reachability.mentions("VaultPdfRecoveryUi.kt", "VaultPdfRecovery.applyDraft(context, selected.draft)"))
        assertTrue(Reachability.mentions("VaultPdfRecoveryUi.kt", "VaultPdfRecovery.recover(prompt.root, context"))
        assertTrue(Reachability.mentions("VaultPdfRecovery.kt", "VaultPdfTransactions.replaceIfCurrent("))
    }
}
