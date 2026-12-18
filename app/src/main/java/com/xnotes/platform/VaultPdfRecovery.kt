package com.xnotes.platform

import android.content.Context
import android.net.Uri
import com.xnotes.core.crypt.DocumentFingerprint
import com.xnotes.core.crypt.VaultPdfDraft
import com.xnotes.core.crypt.VaultTransactionChoice
import com.xnotes.core.crypt.VaultTransactionRecord

/** Authenticated recovery operations for an existing PDF. All methods perform blocking IO. */
internal object VaultPdfRecovery {
    data class Snapshot(
        val transactions: List<VaultTransactionRecord>,
        val drafts: List<VaultPdfDraft>,
        val current: DocumentFingerprint?,
        val unreadableDrafts: Boolean,
        val editorSnapshots: List<VaultPdfEditorSnapshot>,
    )

    private fun checkRoot(root: String, uri: String) {
        check(VaultFiles.treeOf(Uri.parse(uri)) == root) { "The PDF belongs to another library." }
    }

    /**
     * Recovery remains discoverable when a failed provider write damaged the
     * envelope header. Draft metadata is inspected only in an unlocked session.
     */
    fun mayHaveRecovery(context: Context, root: String, uri: String): Boolean = runCatching {
        checkRoot(root, uri)
        if (VaultPdfTransactions.pending(context, uri).isNotEmpty()) return@runCatching true
        if (VaultSession.get(root) == null) {
            return@runCatching VaultFiles.isSealed(context.contentResolver, uri) != false ||
                VaultFiles.hasKeyFile(context, root)
        }
        val identity = PdfExports.keyOf(uri)
        val drafts = VaultPdfDrafts.list(context, root)
        val editors = VaultPdfEditorJournal.list(context, root)
        drafts.unreadableIds.isNotEmpty() || editors.unreadableIds.isNotEmpty() ||
            drafts.drafts.any { it.source.identity == identity } ||
            editors.snapshots.any { it.source.identity == identity } ||
            VaultFiles.isSealed(context.contentResolver, uri) != false
    }.getOrDefault(true)

    fun load(context: Context, root: String, uri: String): Snapshot {
        checkRoot(root, uri)
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        return vault.use {
            val transactions = VaultPdfTransactions.pending(context, uri)
            val identity = PdfExports.keyOf(uri)
            val listing = VaultPdfDrafts.list(context, root)
            val drafts = listing.drafts.filter { it.source.identity == identity }
            val editors = VaultPdfEditorJournal.list(context, root)
            val editorSnapshots = editors.snapshots.filter { it.source.identity == identity }
            val current = runCatching { VaultPdfTransactions.currentFingerprint(context, uri) }.getOrNull()
            check(VaultSession.isCurrent(root, ticket)) { "The vault session has ended." }
            Snapshot(transactions, drafts, current, listing.unreadableIds.isNotEmpty() || editors.unreadableIds.isNotEmpty(), editorSnapshots)
        }
    }

    /** The selected stage is verified before any provider write. */
    fun recover(
        root: String, context: Context, record: VaultTransactionRecord,
        choice: VaultTransactionChoice, expected: DocumentFingerprint,
    ) {
        checkRoot(root, record.uri)
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        vault.use {
            VaultPdfTransactions.recover(context, record, vault, choice, expected) { VaultSession.isCurrent(root, ticket) }
        }
    }

    fun finish(root: String, context: Context, record: VaultTransactionRecord): Boolean {
        checkRoot(root, record.uri)
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        return vault.use {
            check(VaultSession.isCurrent(root, ticket)) { "The vault session has ended." }
            VaultPdfTransactions.finishIfWritten(context, record, vault)
        }
    }

    /**
     * Applies only to the exact provider revision the draft was based on.
     * Returns false if the PDF was saved but the draft could not be discarded.
     */
    fun applyDraft(context: Context, draft: VaultPdfDraft): Boolean {
        val source = draft.source
        checkRoot(source.root, source.uri)
        check(PdfExports.keyOf(source.uri) == source.identity) { "The draft belongs to another PDF." }
        return PdfExports.locked(source.uri) {
            check(VaultPdfTransactions.pending(context, source.uri).isEmpty()) { "Resolve the interrupted write first." }
            VaultPdfDrafts.withInput(context, draft) { vault, current, input ->
                VaultPdfTransactions.replaceIfCurrent(
                    context, source.uri, vault, source.base,
                    com.xnotes.core.crypt.VaultDocumentFormat.SEALED,
                    com.xnotes.core.crypt.VaultDocumentFormat.SEALED,
                    current, { input },
                )
            }
            runCatching { VaultPdfDrafts.discard(context, draft) }.isSuccess
        }
    }

    fun discard(context: Context, draft: VaultPdfDraft) = VaultPdfDrafts.discard(context, draft)
}
