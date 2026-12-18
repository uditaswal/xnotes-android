package com.xnotes.core.crypt

/** Whether a draft can be applied to the provider without replacing an external change. */
enum class VaultDraftApplicability { AVAILABLE, CONFLICT, UNREADABLE }

/** Recovery decisions depend on complete provider fingerprints. */
object VaultPdfRecoveryPolicy {
    fun draft(base: DocumentFingerprint, current: DocumentFingerprint?): VaultDraftApplicability = when {
        current == null -> VaultDraftApplicability.UNREADABLE
        current == base -> VaultDraftApplicability.AVAILABLE
        else -> VaultDraftApplicability.CONFLICT
    }

    /** A prepared transaction has never started writing. */
    fun canFinish(record: VaultTransactionRecord, current: DocumentFingerprint?): Boolean {
        if (current == null || record.phase == VaultTransactionPhase.PREPARED) return false
        val expected = if (record.choice == VaultTransactionChoice.ORIGINAL) record.original else record.replacement
        return current == expected
    }
}
