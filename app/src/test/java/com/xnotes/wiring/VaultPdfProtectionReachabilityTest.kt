package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPdfProtectionReachabilityTest {
    @Test fun conversionUsesTheSharedTransactionAndPendingGuards() {
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "PdfExports.locked(uri)"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "PdfExports.hasPendingLocked(uri)"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "VaultPdfTransactions.pendingLocked(context, uri)"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "VaultPdfTransactions.convertLocked("))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "VaultPdfEditorJournal.list(context, root)"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "withSealedPdfPrivacy(context, uri, convert)"))
        assertTrue(Reachability.mentions("VaultPdfTransactions.kt", "withSealedPdfPrivacy(context, record.uri, recover)"))
        assertTrue(Reachability.mentions("VaultPdfTransactions.kt", "VaultPdfConversion(store(context)).convert("))
        assertTrue(Reachability.mentions("VaultPdfTransactions.kt", "VaultFiles.requirePlainAllowed(context, Uri.parse(record.uri))"))
    }
}
