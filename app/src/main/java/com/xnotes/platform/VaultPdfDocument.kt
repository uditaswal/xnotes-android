package com.xnotes.platform

import android.content.Context
import android.net.Uri
import com.xnotes.core.crypt.DocumentFingerprint
import com.xnotes.core.crypt.VaultDocumentFormat
import com.xnotes.core.crypt.VaultPdfDraft
import com.xnotes.core.crypt.VaultPdfDraftSource
import java.io.Closeable
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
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
        val consumer = VaultPdfConsumers.acquire(uri)
        val saveLock = Any()
        var references = 1
        var draft: VaultPdfDraft? = null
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
    fun openRenderer(file: java.io.File): PdfSource {
        val lease = retainSource()
        return try {
            PdfSource.openVault(lease, file, VaultPdfConsumers.acquire(uri))
        } catch (e: Throwable) {
            lease.close()
            throw e
        }
    }

    fun retainSource(): VaultPdfWorkspace.Lease = synchronized(shared) {
        check(!closed) { "The PDF document is closed." }
        shared.lease.retain()
    }

    /**
     * Journals an editor snapshot against the current provider revision. The
     * save lock keeps a concurrent PDF commit from advancing that revision
     * while the snapshot is being published.
     */
    fun journal(
        previous: VaultPdfEditorSnapshot?,
        pendingRedaction: Boolean,
        write: (OutputStream) -> Unit,
    ): VaultPdfEditorSnapshot {
        val operation = retain()
        try {
            return synchronized(shared.saveLock) {
                check(VaultSession.isCurrent(shared.root, shared.generation)) { "The vault session changed." }
                val source = VaultPdfDraftSource(shared.root, shared.uri, PdfExports.keyOf(shared.uri), shared.revision)
                check(previous == null || previous.source.root == shared.root && previous.source.uri == shared.uri) {
                    "The editor snapshot belongs to another PDF."
                }
                // Our own successful PDF save can advance the base while an editor snapshot is queued.
                // Publish a new record before removing the old one when the base changed.
                val sameBase = previous?.takeIf { it.source == source }
                val next = VaultPdfEditorJournal.save(shared.context, source, sameBase, shared.generation, pendingRedaction, write)
                if (previous != null && sameBase == null) {
                    runCatching { VaultPdfEditorJournal.discard(shared.context, previous, shared.generation) }
                }
                next
            }
        } finally {
            operation.close()
        }
    }

    /** Removes only the exact journal revision associated with a completed save. */
    fun discardJournal(snapshot: VaultPdfEditorSnapshot) {
        val operation = retain()
        try {
            synchronized(shared.saveLock) {
                check(snapshot.source.root == shared.root && snapshot.source.uri == shared.uri)
                VaultPdfEditorJournal.discard(shared.context, snapshot, shared.generation)
            }
        } finally {
            operation.close()
        }
    }

    /** Durably encrypts a complete private PDF before any provider write. */
    fun checkpoint(input: () -> InputStream): VaultPdfDraft {
        val operation = retain()
        try {
            return synchronized(shared.saveLock) {
                check(VaultSession.isCurrent(shared.root, shared.generation)) { "The vault session changed." }
                val source = VaultPdfDraftSource(shared.root, shared.uri, PdfExports.keyOf(shared.uri), shared.revision)
                VaultPdfDrafts.save(shared.context, source, shared.draft, input, shared.generation).also {
                    shared.draft = it
                }
            }
        } finally {
            operation.close()
        }
    }

    /**
     * Commits exactly the checkpointed bytes. A failed write leaves the encrypted draft
     * available for recovery. A successful write can leave a draft if its removal fails.
     */
    fun commitCheckpoint(draft: VaultPdfDraft, input: () -> InputStream): Boolean {
        val operation = retain()
        try {
            return synchronized(shared.saveLock) {
                check(shared.draft == draft) { "The PDF checkpoint changed." }
                PdfExports.locked(shared.uri) {
                    val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(shared.root)) { "The vault is locked." }
                    vault.use {
                        check(ticket == shared.generation) { "The vault session changed." }
                        shared.revision = VaultPdfTransactions.replaceIfCurrent(
                            shared.context, shared.uri, vault, shared.revision, VaultDocumentFormat.SEALED,
                            VaultDocumentFormat.SEALED, { VaultSession.isCurrent(shared.root, ticket) },
                        ) {
                            val digest = MessageDigest.getInstance("SHA-256")
                            val stream = DigestInputStream(input(), digest)
                            object : FilterInputStream(stream) {
                                private var size = 0L
                                override fun read(): Int = `in`.read().also { if (it >= 0) size++ }
                                override fun read(b: ByteArray, off: Int, len: Int): Int =
                                    `in`.read(b, off, len).also { if (it > 0) size += it }
                                override fun close() {
                                    super.close()
                                    val hash = digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 255) }
                                    check(size == draft.content.length && hash == draft.content.sha256) {
                                        "The PDF changed after its checkpoint."
                                    }
                                }
                            }
                        }
                    }
                }
                val removed = runCatching {
                    VaultPdfDrafts.discard(shared.context, draft, shared.generation)
                }.isSuccess
                // The provider revision advanced even when draft cleanup failed.
                shared.draft = null
                removed
            }
        } finally {
            operation.close()
        }
    }

    /** Saves a repeatable snapshot through the same durable checkpoint path. */
    fun save(replacement: () -> InputStream) {
        val draft = checkpoint(replacement)
        commitCheckpoint(draft, replacement)
    }

    override fun close() {
        synchronized(shared) {
            if (!closed) {
                closed = true
                shared.references--
                if (shared.references == 0) {
                    try {
                        shared.lease.close()
                    } finally {
                        shared.consumer.close()
                    }
                }
            }
        }
    }

    companion object {
        /**
         * Restores an authenticated editor bundle without changing the provider. The provider
         * must still match the base shown in recovery, including after bundle decoding.
         */
        fun <T> restore(
            context: Context,
            snapshot: VaultPdfEditorSnapshot,
            generation: Long,
            decode: (InputStream, java.io.File, java.io.File) -> T,
        ): Triple<T, VaultPdfDocument, Boolean> {
            val source = snapshot.source
            check(VaultFiles.treeOf(Uri.parse(source.uri)) == source.root)
            check(PdfExports.keyOf(source.uri) == source.identity)
            return PdfExports.locked(source.uri) {
                val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(source.root)) { "The vault is locked." }
                vault.use {
                    check(ticket == generation)
                    check(VaultPdfTransactions.pending(context, source.uri).isEmpty()) { "Resolve the interrupted write first." }
                    fun checkBase() {
                        check(VaultSession.isCurrent(source.root, ticket)) { "The vault session changed." }
                        check(VaultPdfTransactions.fingerprint(context, source.uri, vault, VaultDocumentFormat.SEALED) == source.base) {
                            "The PDF has changed since this snapshot was made."
                        }
                    }
                    checkBase()
                    VaultPdfEditorJournal.restore(context, snapshot, ticket, decode).use { restored ->
                        checkBase()
                        val lease = restored.lease.retain()
                        try {
                            val shared = Shared(context.applicationContext, source.uri, source.root, ticket, lease, source.base)
                            Triple(restored.value, VaultPdfDocument(shared), restored.pendingRedaction)
                        } catch (e: Throwable) {
                            lease.close()
                            throw e
                        }
                    }
                }
            }
        }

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
