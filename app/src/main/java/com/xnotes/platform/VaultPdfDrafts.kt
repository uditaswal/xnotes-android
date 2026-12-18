package com.xnotes.platform

import android.content.Context
import com.xnotes.core.crypt.Vault
import com.xnotes.core.crypt.VaultPdfDraft
import com.xnotes.core.crypt.VaultPdfDraftListing
import com.xnotes.core.crypt.VaultPdfDraftSource
import com.xnotes.core.crypt.VaultPdfDraftStore
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Access to encrypted PDF drafts for the currently unlocked library.
 * Call these blocking operations on a worker thread. A revoked session
 * interrupts copying, and a failed restore must be discarded by its caller.
 */
object VaultPdfDrafts {
    private fun store(context: Context) = VaultPdfDraftStore(
        File(context.applicationContext.noBackupFilesDir, "vault-pdf-drafts"),
    )

    private fun <T> session(root: String, expectedGeneration: Long? = null, block: (Vault, () -> Boolean) -> T): T {
        val (generation, vault) = VaultSession.borrowSnapshot(root) ?: error("The vault is locked.")
        return vault.use {
            check(expectedGeneration == null || expectedGeneration == generation) { "The vault session changed." }
            block(it) { VaultSession.isCurrent(root, generation) }
        }
    }

    fun list(context: Context, root: String): VaultPdfDraftListing =
        session(root) { vault, current -> store(context).list(root, vault, current) }

    /** The input supplies a complete PDF from the editor's private workspace. */
    fun save(
        context: Context,
        source: VaultPdfDraftSource,
        previous: VaultPdfDraft?,
        input: () -> InputStream,
        generation: Long? = null,
    ): VaultPdfDraft = session(source.root, generation) { vault, current ->
        store(context).save(source, previous, vault, current, input)
    }

    /** The caller must discard [output] if this operation fails. */
    fun restore(context: Context, draft: VaultPdfDraft, output: OutputStream) =
        session(draft.source.root) { vault, current -> store(context).restore(draft, vault, current, output) }

    /** Runs a consumer with the authenticated draft and its live vault snapshot. */
    internal fun <T> withInput(context: Context, draft: VaultPdfDraft, block: (Vault, () -> Boolean, InputStream) -> T): T =
        session(draft.source.root) { vault, current ->
            store(context).withVerifiedInput(draft, vault, current) { input -> block(vault, current, input) }
        }

    fun discard(context: Context, draft: VaultPdfDraft, generation: Long? = null) =
        session(draft.source.root, generation) { vault, current -> store(context).discard(draft, vault, current) }

    fun prune(context: Context, root: String) =
        session(root) { vault, current -> store(context).prune(vault, current) }
}
