package com.xnotes.ui

import com.xnotes.core.model.Document
import com.xnotes.platform.VaultPdfDocument
import java.util.IdentityHashMap

/**
 * Owns vault handles for editor documents. Parking transfers the same document and its handle.
 * A save snapshot must retain a separate handle until its worker finishes.
 */
internal object VaultPdfOwners {
    private val documents = IdentityHashMap<Document, VaultPdfDocument>()

    /** Transfers ownership of [vault] to [document]. */
    @Synchronized
    fun attach(document: Document, vault: VaultPdfDocument) {
        check(!documents.containsKey(document)) { "The document already owns a vault PDF." }
        documents[document] = vault
    }

    @Synchronized
    fun contains(document: Document): Boolean = documents.containsKey(document)

    @Synchronized
    fun isOpen(uri: String): Boolean = documents.values.any { it.uri == uri }

    @Synchronized
    fun revoked(document: Document): Boolean = documents[document]?.isAvailable() == false

    @Synchronized
    fun retain(document: Document): VaultPdfDocument? = documents[document]?.retain()

    @Synchronized
    fun renderer(document: Document) = document.pdfFile?.let { documents[document]?.openRenderer(it) }

    @Synchronized
    fun release(document: Document) {
        VaultEditorJournals.retire(document)
        documents.remove(document)?.close()
    }
}
