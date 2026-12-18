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
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "withSealedPdfPrivacy(context, uri, convert, hashes)"))
        assertTrue(Reachability.mentions("VaultPdfTransactions.kt", "withSealedPdfPrivacy(context, record.uri, recover, hashes)"))
        assertTrue(Reachability.mentions("VaultPdfTransactions.kt", "VaultPdfConversion(store(context)).convert("))
        assertTrue(Reachability.mentions("VaultPdfTransactions.kt", "VaultFiles.requirePlainAllowed(context, Uri.parse(record.uri))"))
    }
    @Test fun sealingClearsEveryPersistentPreviewBeforeWriting() {
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "purgeAll()"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "PdfOcr.withoutLegacyCache(context)"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "PdfOcr.withoutSourceCache(context, uri, hashes)"))
        assertTrue(Reachability.mentions("VaultPdfProtection.kt", "NoteSearchIndexer.withSealedPrivacy(context, uri, write)"))
        assertTrue(Reachability.mentions("PdfOcr.kt", "epoch != cacheEpoch"))
        assertTrue(Reachability.mentions("PdfOcr.kt", "cacheVersions[key] = Math.incrementExact(cacheVersions[key] ?: 0L)"))
        assertTrue(Reachability.mentions("PdfOcr.kt", "version != (cacheVersions[key] ?: 0L)"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "VaultPdfConsumers.acquire(uri).use"))
    }

    @org.junit.Test fun guardedConversionDispatchIsConnected() {
        assertTrue(Reachability.mentions("VaultActions.kt", "VaultPdfProtection.change("))
        assertTrue(Reachability.mentions("VaultActions.kt", "VaultPdfProtection.explorerEnabled()"))
        assertTrue(Reachability.mentions("VaultPdfDocument.kt", "VaultPdfConsumers.acquire(uri)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultPdfEditorConsumers.attach("))
    }
}
