package com.xnotes.ui

import com.xnotes.core.model.Document
import java.io.Closeable
import java.util.IdentityHashMap

/** Keeps ordinary editor PDFs admitted while visible or parked. */
internal object VaultPdfEditorConsumers {
    private val documents = IdentityHashMap<Document, Closeable>()

    @Synchronized
    fun attach(document: Document, consumer: Closeable) {
        check(document !in documents) { "The PDF is already held." }
        documents[document] = consumer
    }

    @Synchronized
    fun contains(document: Document) = document in documents

    @Synchronized
    fun release(document: Document) {
        documents.remove(document)?.close()
    }
}
