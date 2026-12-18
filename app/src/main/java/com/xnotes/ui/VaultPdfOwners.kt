package com.xnotes.ui

import com.xnotes.core.model.Document
import com.xnotes.platform.VaultPdfDocument
import com.xnotes.platform.VaultSession
import java.util.IdentityHashMap

/**
 * Owns vault handles for editor documents. Parking transfers the same document and its handle.
 * A save snapshot must retain a separate handle until its worker finishes.
 */
internal object VaultPdfOwners {
    private val documents = IdentityHashMap<Document, VaultPdfDocument>()

    init {
        VaultSession.onRevoked { revokeUnavailable() }
    }

    /**
     * Release visible and parked owners while retaining their identity until the tab closes.
     * The identity keeps the locked screen and secure window in place. Workers hold their
     * own handles and release them after their work stops.
     */
    @Synchronized
    internal fun revokeUnavailable() {
        for ((document, vault) in documents) {
            if (!vault.isAvailable()) {
                VaultEditorJournals.retire(document)
                vault.close()
            }
        }
    }

    /** Transfers ownership of [vault] to [document]. */
    @Synchronized
    fun attach(document: Document, vault: VaultPdfDocument) {
        check(!documents.containsKey(document)) { "The document already owns a vault PDF." }
        check(vault.isAvailable()) { "The vault is locked." }
        documents[document] = vault
    }

    @Synchronized
    fun contains(document: Document): Boolean = documents.containsKey(document)

    @Synchronized
    fun isOpen(uri: String): Boolean = documents.values.any { it.uri == uri && it.isAvailable() }

    @Synchronized
    fun revoked(document: Document): Boolean = documents[document]?.isAvailable() == false

    @Synchronized
    fun retain(document: Document): VaultPdfDocument? = documents[document]?.takeIf { it.isAvailable() }?.retain()

    @Synchronized
    fun renderer(document: Document) = document.pdfFile?.let { documents[document]?.openRenderer(it) }

    @Synchronized
    fun release(document: Document) {
        VaultEditorJournals.retire(document)
        documents.remove(document)?.close()
    }
}
