package com.xnotes.platform

import android.content.Context
import android.net.Uri
import com.xnotes.core.crypt.DocumentFingerprint
import com.xnotes.core.crypt.VaultDocumentFormat
import java.io.Closeable
import java.io.FilterInputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * An authenticated PDF source and its provider revision. This is for the editor's dedicated
 * vault path only. Consumers must retain a lease while using the source and must not share it.
 */
internal class VaultPdfDocument private constructor(private val shared: Shared) : Closeable {
    private class Shared(
        val context: Context,
        val uri: String,
        val root: String,
        val generation: Long,
        val lease: VaultPdfWorkspace.Lease,
        var revision: DocumentFingerprint,
    ) {
        val saveLock = Any()
        var references = 1
    }

    private var closed = false
    val uri: String get() = shared.uri

    /** Tabs and save snapshots each own a handle. All handles share the latest revision. */
    fun retain(): VaultPdfDocument = synchronized(shared) {
        check(!closed && shared.lease.isAvailable()) { "The PDF document is no longer available." }
        shared.references++
        VaultPdfDocument(shared)
    }

    fun isAvailable(): Boolean = synchronized(shared) { !closed && shared.lease.isAvailable() }

    /** The renderer releases its lease after the native PDFium handle closes. */
    fun openRenderer(file: java.io.File): PdfSource = PdfSource.openVault(retainSource(), file)

    fun retainSource(): VaultPdfWorkspace.Lease = synchronized(shared) {
        check(!closed) { "The PDF document is closed." }
        shared.lease.retain()
    }

    /** Writes a full plaintext revision through the encrypted transaction service. */
    fun save(replacement: () -> InputStream) {
        val operation = retain()
        try {
            synchronized(shared.saveLock) {
                PdfExports.locked(shared.uri) {
                    val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(shared.root)) { "The vault is locked." }
                    vault.use {
                        check(ticket == shared.generation) { "The vault session changed." }
                        shared.revision = VaultPdfTransactions.replace(
                            shared.context, shared.uri, vault, shared.revision, VaultDocumentFormat.SEALED,
                            VaultDocumentFormat.SEALED, replacement,
                        )
                    }
                }
            }
        } finally {
            operation.close()
        }
    }

    override fun close() {
        synchronized(shared) {
            if (!closed) {
                closed = true
                shared.references--
                if (shared.references == 0) shared.lease.close()
            }
        }
    }

    companion object {
        /** Captures the exact provider bytes used for the authenticated source. IO. */
        fun open(context: Context, uri: String): VaultPdfDocument = PdfExports.locked(uri) {
            check(VaultPdfTransactions.pending(context, uri).isEmpty()) { "This PDF needs recovery first." }
            val target = Uri.parse(uri)
            val root = checkNotNull(VaultFiles.treeOf(target)) { "The PDF has no vault root." }
            val (generation, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
            vault.use {
                val digest = MessageDigest.getInstance("SHA-256")
                var length = 0L
                val input = checkNotNull(context.contentResolver.openInputStream(target)) { "Cannot read the PDF." }
                var opened: VaultPdfWorkspace.Lease? = null
                try {
                    input.use { raw ->
                        val counted = object : FilterInputStream(raw) {
                            override fun read(): Int = `in`.read().also { if (it >= 0) length++ }
                            override fun read(b: ByteArray, off: Int, len: Int): Int =
                                `in`.read(b, off, len).also { if (it > 0) length += it }
                        }
                        opened = VaultPdfSessions.initialize(context).open(
                            root, generation, vault, DigestInputStream(counted, digest),
                        )
                    }
                    val fingerprint = DocumentFingerprint(
                        length, digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 255) },
                    )
                    VaultPdfDocument(Shared(context.applicationContext, uri, root, generation, requireNotNull(opened), fingerprint))
                } catch (e: Throwable) {
                    opened?.close()
                    throw e
                }
            }
        }
    }
}
