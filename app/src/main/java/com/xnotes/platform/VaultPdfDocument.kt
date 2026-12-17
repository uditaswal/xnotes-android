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
internal class VaultPdfDocument private constructor(
    private val context: Context,
    val uri: String,
    private val root: String,
    private val generation: Long,
    private val lease: VaultPdfWorkspace.Lease,
    private var revision: DocumentFingerprint,
) : Closeable {
    private var closed = false

    @Synchronized
    fun retainSource(): VaultPdfWorkspace.Lease {
        check(!closed) { "The PDF document is closed." }
        return lease.retain()
    }

    /** Writes a full plaintext revision through the encrypted transaction service. */
    @Synchronized
    fun save(replacement: () -> InputStream) {
        check(!closed) { "The PDF document is closed." }
        PdfExports.locked(uri) {
            val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
            vault.use {
                check(ticket == generation) { "The vault session changed." }
                revision = VaultPdfTransactions.replace(
                    context, uri, vault, revision, VaultDocumentFormat.SEALED,
                    VaultDocumentFormat.SEALED, replacement,
                )
            }
        }
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            lease.close()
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
                    VaultPdfDocument(context.applicationContext, uri, root, generation, requireNotNull(opened), fingerprint)
                } catch (e: Throwable) {
                    opened?.close()
                    throw e
                }
            }
        }
    }
}
