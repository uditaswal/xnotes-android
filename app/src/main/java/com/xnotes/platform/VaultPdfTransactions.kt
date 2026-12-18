package com.xnotes.platform

import android.content.Context
import android.net.Uri
import com.xnotes.core.crypt.DocumentFingerprint
import com.xnotes.core.crypt.Vault
import com.xnotes.core.crypt.VaultDocumentFormat
import com.xnotes.core.crypt.VaultPdfConversion
import com.xnotes.core.crypt.VaultDocumentTransaction
import com.xnotes.core.crypt.VaultTransactionContents
import com.xnotes.core.crypt.VaultTransactionChoice
import com.xnotes.core.crypt.VaultTransactionDocument
import com.xnotes.core.crypt.VaultTransactionRecord
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Private PDF recovery storage and SAF access. This service is not an entry point
 * for locking PDFs until the editor and other consumers enforce vault policy.
 */
object VaultPdfTransactions {
    private fun store(context: Context) = VaultDocumentTransaction(
        File(context.applicationContext.noBackupFilesDir, "vault-pdf-transactions"),
    )

    private fun document(context: Context, uri: String): VaultTransactionDocument =
        object : VaultTransactionDocument {
            override val uri = uri
            override val identity = PdfExports.keyOf(uri)
            override fun read() = context.contentResolver.openInputStream(Uri.parse(uri))
                ?: throw IOException("Cannot read the PDF.")
            override fun replace() = context.contentResolver.openOutputStream(Uri.parse(uri), "wt")
                ?: throw IOException("Cannot replace the PDF.")
        }

    /** Lists interrupted operations. An unreadable journal must block normal writes. */
    fun pending(context: Context, uri: String): List<VaultTransactionRecord> =
        PdfExports.locked(uri) { pendingLocked(context, uri) }

    /** The caller holds the document lock. An unreadable journal throws. */
    internal fun pendingLocked(context: Context, uri: String): List<VaultTransactionRecord> =
        store(context).pending().filter { it.identity == PdfExports.keyOf(uri) }

    /** Fingerprints the complete source when opening it for editing. */
    fun fingerprint(context: Context, uri: String, vault: Vault, format: VaultDocumentFormat): DocumentFingerprint =
        PdfExports.locked(uri) { store(context).fingerprint(document(context, uri), vault, format) }

    /** Replaces a PDF from plaintext using the fingerprint captured when it was opened. */
    fun replace(
        context: Context,
        uri: String,
        vault: Vault,
        expectedOriginal: DocumentFingerprint,
        originalFormat: VaultDocumentFormat,
        replacementFormat: VaultDocumentFormat,
        replacement: () -> InputStream,
    ) = replaceIfCurrent(context, uri, vault, expectedOriginal, originalFormat, replacementFormat, { true }, replacement)

    /** Checks authorization again immediately before opening the provider for writing. */
    fun replaceIfCurrent(
        context: Context,
        uri: String,
        vault: Vault,
        expectedOriginal: DocumentFingerprint,
        originalFormat: VaultDocumentFormat,
        replacementFormat: VaultDocumentFormat,
        mayWrite: () -> Boolean,
        replacement: () -> InputStream,
    ) = PdfExports.locked(uri) {
        store(context).replace(
            document(context, uri), vault, expectedOriginal, originalFormat, replacementFormat, mayWrite, replacement,
        )
    }

    /** Classifies the current bytes without changing the provider. */
    fun inspect(context: Context, record: VaultTransactionRecord): VaultTransactionContents =
        PdfExports.locked(record.uri) { store(context).inspect(record, document(context, record.uri)) }

    /** The caller holds the folder policy and document locks. */
    internal fun convertLocked(
        context: Context, uri: String, vault: Vault, from: VaultDocumentFormat, to: VaultDocumentFormat,
        authorized: () -> Boolean, expectedPdf: DocumentFingerprint? = null,
    ): DocumentFingerprint =
        VaultPdfConversion(store(context)).convert(document(context, uri), vault, from, to, expectedPdf, authorized)

    /** Reads the current bytes even if a failed write left an invalid vault envelope. */
    fun currentFingerprint(context: Context, uri: String): DocumentFingerprint =
        PdfExports.locked(uri) { store(context).currentFingerprint(document(context, uri)) }

    /** Finishes a write that already reached the provider in full. */
    fun finishIfWritten(context: Context, record: VaultTransactionRecord, vault: Vault): Boolean =
        PdfExports.locked(record.uri) { store(context).finishIfWritten(record, document(context, record.uri), vault) }

    /** Applies a user's recovery choice after checking the displayed provider fingerprint. */
    fun recover(
        context: Context,
        record: VaultTransactionRecord,
        vault: Vault,
        choice: VaultTransactionChoice,
        expectedCurrent: DocumentFingerprint,
        mayWrite: () -> Boolean = { true },
    ) = VaultPdfConsumers.conversion(record.uri).use {
        VaultFiles.withFolderPolicy {
            PdfExports.locked(record.uri) {
                val saved = pendingLocked(context, record.uri).singleOrNull { it.id == record.id }
                check(saved == record) { "The recovery record changed." }
                val format = if (choice == VaultTransactionChoice.ORIGINAL) record.originalFormat else record.replacementFormat
                if (format == VaultDocumentFormat.PLAIN) {
                    VaultFiles.requirePlainAllowed(context, Uri.parse(record.uri))
                }
                val target = document(context, record.uri)
                val guarded = object : VaultTransactionDocument {
                    override val uri = target.uri
                    override val identity = target.identity
                    override fun read(): InputStream = target.read()
                    override fun replace(): java.io.OutputStream {
                        check(mayWrite()) { "The vault session has ended." }
                        return object : java.io.FilterOutputStream(target.replace()) {
                            override fun write(b: Int) {
                                check(mayWrite()) { "The vault session has ended." }
                                out.write(b)
                            }
                            override fun write(b: ByteArray, off: Int, len: Int) {
                                check(mayWrite()) { "The vault session has ended." }
                                out.write(b, off, len)
                            }
                        }
                    }
                }
                val recover = { store(context).recover(record, guarded, vault, choice, expectedCurrent, mayWrite) }
                if (format == VaultDocumentFormat.SEALED) {
                    val hashes = buildSet {
                        if (record.originalFormat == VaultDocumentFormat.PLAIN) add(record.original.sha256)
                        if (record.replacementFormat == VaultDocumentFormat.PLAIN) add(record.replacement.sha256)
                        val actual = currentFingerprint(context, record.uri)
                        if (actual == record.original && record.originalFormat == VaultDocumentFormat.PLAIN ||
                            actual == record.replacement && record.replacementFormat == VaultDocumentFormat.PLAIN
                        ) {
                            addAll(VaultPdfOcrPrivacy.hashes(context, record.uri, mayWrite))
                        }
                    }
                    withSealedPdfPrivacy(context, record.uri, recover, hashes)
                } else {
                    recover()
                    NoteSearchIndexer.saved(context, record.uri)
                }
            }
        }
    }
}
