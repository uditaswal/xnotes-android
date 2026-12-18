package com.xnotes.platform

import android.content.Context
import com.xnotes.core.crypt.VaultEditorBundle
import com.xnotes.core.crypt.VaultPdfDraft
import com.xnotes.core.crypt.VaultPdfDraftSource
import com.xnotes.core.crypt.VaultPdfDraftStore
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

/** A durable encrypted Xnote snapshot of an unsaved vault PDF editor document. */
internal data class VaultPdfEditorSnapshot internal constructor(internal val record: VaultPdfDraft) {
    val id: String get() = record.id
    val revision: Long get() = record.revision
    val source: VaultPdfDraftSource get() = record.source
}

internal data class VaultPdfEditorListing(
    val snapshots: List<VaultPdfEditorSnapshot>,
    val unreadableIds: List<String>,
)

/**
 * Stores the editable Xnote bundle, including the source PDF and referenced assets.
 * All operations perform blocking IO and must run on a worker. The caller retains
 * the document's private workspace while [save] serializes its snapshot.
 */
internal object VaultPdfEditorJournal {
    private const val MAGIC = 0x58504A31

    private fun store(context: Context) = VaultPdfDraftStore(
        File(context.applicationContext.noBackupFilesDir, "vault-pdf-editor-journal"),
    )

    fun list(context: Context, root: String): VaultPdfEditorListing {
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        return vault.use {
            val listing = store(context).list(root, vault) { VaultSession.isCurrent(root, ticket) }
            VaultPdfEditorListing(listing.drafts.map(::VaultPdfEditorSnapshot), listing.unreadableIds)
        }
    }

    /**
     * Writes a complete Xnote ZIP directly to encryption. [write] may close its
     * stream. Supply the previous snapshot to reject stale writers.
     */
    fun save(
        context: Context,
        source: VaultPdfDraftSource,
        previous: VaultPdfEditorSnapshot?,
        generation: Long,
        pendingRedaction: Boolean,
        write: (OutputStream) -> Unit,
    ): VaultPdfEditorSnapshot {
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(source.root)) { "The vault is locked." }
        return vault.use {
            check(ticket == generation) { "The vault session changed." }
            val record = store(context).saveFromWriter(
                source, previous?.record, vault, { VaultSession.isCurrent(source.root, ticket) },
                validate = { input ->
                    val header = DataInputStream(input)
                    check(header.readInt() == MAGIC) { "Invalid PDF editor snapshot." }
                    header.readBoolean()
                    VaultEditorBundle.validate(input) { VaultSession.isCurrent(source.root, ticket) }
                },
            ) { output ->
                DataOutputStream(output).apply {
                    writeInt(MAGIC)
                    writeBoolean(pendingRedaction)
                    flush()
                }
                write(output)
            }
            VaultPdfEditorSnapshot(record)
        }
    }

    /**
     * A restored value and its extracted files share one lease. Keep it until
     * every renderer and asset consumer has closed. Nothing is written to the
     * provider. Compare [VaultPdfEditorSnapshot.source] with the provider before
     * applying the restored edits.
     */
    class Restored<T> internal constructor(
        val value: T,
        val lease: VaultPdfWorkspace.Lease,
        val pendingRedaction: Boolean,
    ) : Closeable {
        override fun close() = lease.close()
    }

    /**
     * Authenticates the whole snapshot before decoding. [decode] must extract
     * both PDF and other assets into the supplied private directory.
     */
    fun <T> restore(
        context: Context,
        snapshot: VaultPdfEditorSnapshot,
        generation: Long,
        decode: (InputStream, File, File) -> T,
    ): Restored<T> {
        val root = snapshot.source.root
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        return vault.use {
            check(ticket == generation) { "The vault session changed." }
            val current = { VaultSession.isCurrent(root, ticket) }
            val lease = VaultPdfSessions.initialize(context).restoreBundle(root, ticket) { output ->
                store(context).restore(snapshot.record, vault, current, output)
            }
            try {
                val expanded = lease.source.inputStream().use { file ->
                    val header = DataInputStream(file)
                    check(header.readInt() == MAGIC) { "Invalid PDF editor snapshot." }
                    header.readBoolean()
                    VaultEditorBundle.validate(file, current)
                }
                check(expanded <= lease.assets.usableSpace) { "There is not enough space to restore the PDF." }
                val (value, pendingRedaction) = lease.source.inputStream().use { file ->
                    val header = DataInputStream(file)
                    check(header.readInt() == MAGIC) { "Invalid PDF editor snapshot." }
                    val pending = header.readBoolean()
                    val guarded = object : FilterInputStream(file) {
                        override fun read(): Int {
                            check(current()) { "The vault is locked." }
                            return `in`.read()
                        }
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            check(current()) { "The vault is locked." }
                            return `in`.read(b, off, len)
                        }
                    }
                    guarded.use { decode(it, lease.assets, lease.assets) } to pending
                }
                check(current() && lease.isAvailable()) { "The vault is locked." }
                Restored(value, lease, pendingRedaction)
            } catch (e: Throwable) {
                try {
                    lease.close()
                } catch (close: Throwable) {
                    e.addSuppressed(close)
                }
                throw e
            }
        }
    }

    /** Discards only the selected authenticated revision. */
    fun discard(context: Context, snapshot: VaultPdfEditorSnapshot, generation: Long) {
        val root = snapshot.source.root
        val (ticket, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        vault.use {
            check(ticket == generation) { "The vault session changed." }
            store(context).discard(snapshot.record, vault) { VaultSession.isCurrent(root, ticket) }
        }
    }
}
