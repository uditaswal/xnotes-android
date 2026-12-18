package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.crypt.DocumentFingerprint
import com.xnotes.core.crypt.VaultDocumentFormat
import com.xnotes.core.util.DocumentKind

/**
 * Converts one PDF's envelope while holding the same document lock as PDF writers.
 * Consumers must release their handles before conversion. All methods perform blocking IO.
 * The explorer entry remains gated until folder policy and all consumers support conversion.
 */
internal object VaultPdfProtection {
    data class Result(val changed: Boolean, val revision: DocumentFingerprint)

    /** Folder policy and all plaintext consumers must support conversion first. */
    fun explorerEnabled(): Boolean = false

    /**
     * The supplied generation binds the request to the session that authorized it.
     * [canConvert] must be safe to call on the worker and reject open editors or
     * other consumers that cannot be suspended.
     */
    fun change(
        context: Context,
        uri: String,
        seal: Boolean,
        generation: Long,
        canConvert: () -> Boolean,
    ): Result = VaultPdfConsumers.conversion(uri).use {
        VaultFiles.withFolderPolicy {
            val target = Uri.parse(uri)
            val root = checkNotNull(VaultFiles.treeOf(target)) { "The PDF has no library." }
            val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
            vault.use {
                check(ticket == generation) { "The vault session changed." }
                PdfExports.locked(uri) {
                    fun authorized() = VaultSession.isCurrent(root, ticket) && canConvert()
                    check(authorized()) { "The PDF is in use or the vault is locked." }
                    check(!PdfExports.isHeld(uri)) { "The PDF is open." }
                    check(!PdfExports.hasPendingLocked(uri)) { "The PDF has a pending export." }
                    check(VaultPdfTransactions.pendingLocked(context, uri).isEmpty()) { "The PDF needs recovery first." }
                    val identity = PdfExports.keyOf(uri)
                    val drafts = VaultPdfDrafts.list(context, root)
                    val editors = VaultPdfEditorJournal.list(context, root)
                    check(drafts.unreadableIds.isEmpty() && editors.unreadableIds.isEmpty() &&
                        drafts.drafts.none { it.source.identity == identity } &&
                        editors.snapshots.none { it.source.identity == identity }
                    ) { "Resolve the PDF's saved drafts before changing its protection." }
                    check(authorized()) { "The vault session changed." }
                    val cursor = context.contentResolver.query(
                        target, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
                    ) ?: error("The PDF could not be identified.")
                    val name = cursor.use {
                        check(it.moveToFirst()) { "The PDF could not be identified." }
                        it.getString(0)
                    }
                    check(DocumentKind.ofName(name.orEmpty()) == DocumentKind.PDF) { "The document is not a PDF." }
                    val sealed = checkNotNull(VaultFiles.isSealed(context.contentResolver, uri)) { "The PDF could not be read." }
                    if (!seal) VaultFiles.requirePlainAllowed(context, target)
                    val from = if (sealed) VaultDocumentFormat.SEALED else VaultDocumentFormat.PLAIN
                    val to = if (seal) VaultDocumentFormat.SEALED else VaultDocumentFormat.PLAIN
                    val convert = { VaultPdfTransactions.convertLocked(context, uri, vault, from, to, ::authorized) }
                    val revision = if (seal && !sealed) {
                        val hashes = VaultPdfOcrPrivacy.hashes(context, uri, ::authorized)
                        withSealedPdfPrivacy(context, uri, convert, hashes)
                    } else convert()
                    if (sealed && !seal) NoteSearchIndexer.saved(context, uri)
                    Result(sealed != seal, revision)
                }
            }
        }
    }
}

/** Clears persistent previews and excludes concurrent indexing or pinning during a seal. */
internal fun <T> withSealedPdfPrivacy(
    context: Context, uri: String, write: () -> T, hashes: Set<String> = emptySet(),
): T {
    // Invalidate all aliases and modified-time keys while conversion excludes readers.
    NoteThumbnailCache(java.io.File(context.applicationContext.filesDir, "note_thumbs")).purgeAll()
    return PdfOcr.withoutLegacyCache(context) {
        PdfOcr.withoutSourceCache(context, uri, hashes) {
            StickyWidgetProvider.withoutPdfPin(context, uri) {
                NoteSearchIndexer.withSealedPrivacy(context, uri, write)
            }
        }
    }
}
