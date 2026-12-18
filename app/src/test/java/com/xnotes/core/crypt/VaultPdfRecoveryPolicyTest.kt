package com.xnotes.core.crypt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPdfRecoveryPolicyTest {
    private val base = DocumentFingerprint(10, "0".repeat(64))
    private val changed = DocumentFingerprint(10, "1".repeat(64))

    @Test fun draftRequiresTheCompleteOriginalFingerprint() {
        assertEquals(VaultDraftApplicability.AVAILABLE, VaultPdfRecoveryPolicy.draft(base, base))
        assertEquals(VaultDraftApplicability.CONFLICT, VaultPdfRecoveryPolicy.draft(base, changed))
        assertEquals(VaultDraftApplicability.CONFLICT, VaultPdfRecoveryPolicy.draft(base, base.copy(length = 11)))
        assertEquals(VaultDraftApplicability.UNREADABLE, VaultPdfRecoveryPolicy.draft(base, null))
    }

    @Test fun finishingRequiresTheJournaledChoiceAndAWritePhase() {
        val record = VaultTransactionRecord(
            "id", "uri", "identity", base, changed, VaultDocumentFormat.SEALED,
            VaultDocumentFormat.SEALED, VaultTransactionPhase.WRITING, VaultTransactionChoice.REPLACEMENT,
        )
        assertTrue(VaultPdfRecoveryPolicy.canFinish(record, changed))
        assertFalse(VaultPdfRecoveryPolicy.canFinish(record, base))
        assertFalse(VaultPdfRecoveryPolicy.canFinish(record.copy(phase = VaultTransactionPhase.PREPARED), changed))
        assertTrue(VaultPdfRecoveryPolicy.canFinish(record.copy(choice = VaultTransactionChoice.ORIGINAL), base))
    }

    @Test fun revokedWritePermissionKeepsRecoveryStages() {
        val directory = java.nio.file.Files.createTempDirectory("vault-recovery-test").toFile()
        try {
            val vault = Vault.fromKey(ByteArray(32) { it.toByte() })
            vault.use {
                var writes = 0
                val document = object : VaultTransactionDocument {
                    override val uri = "content://provider/document/1"
                    override val identity = "provider|1"
                    override fun read() = "original".byteInputStream()
                    override fun replace(): java.io.OutputStream {
                        writes++
                        return java.io.ByteArrayOutputStream()
                    }
                }
                val store = VaultDocumentTransaction(directory)
                val base = store.fingerprint(document, vault, VaultDocumentFormat.PLAIN)
                try {
                    store.replace(document, vault, base, VaultDocumentFormat.PLAIN, VaultDocumentFormat.SEALED,
                        mayWrite = { false }) { "draft".byteInputStream() }
                    throw AssertionError("A revoked write was accepted")
                } catch (_: IllegalStateException) {
                }
                assertEquals(0, writes)
                assertEquals(VaultTransactionPhase.WRITING, store.pending().single().phase)
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
