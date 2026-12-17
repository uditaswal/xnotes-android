package com.xnotes.platform

import android.content.Context
import java.io.File
import java.io.InputStream

/**
 * Owns the process's private PDF workspace. No caller may share its paths or use them after
 * releasing its lease. Opening and cleanup perform disk IO.
 */
internal object VaultPdfSessions {
    private var workspace: VaultPdfWorkspace? = null

    /** Discards abandoned plaintext before restoring any documents. */
    @Synchronized
    fun initialize(context: Context): VaultPdfWorkspace {
        return workspace ?: VaultPdfWorkspace(
            File(context.applicationContext.noBackupFilesDir, "vault-pdf-sessions"),
            VaultSession::isCurrent,
        ).also { workspace = it }
    }

    /** Opens an authenticated source. The caller owns [source] and the returned lease. */
    fun open(context: Context, root: String, source: InputStream): VaultPdfWorkspace.Lease {
        val (generation, vault) = checkNotNull(VaultSession.borrowSnapshot(root)) { "The vault is locked." }
        return vault.use { initialize(context).open(root, generation, it, source) }
    }
}
