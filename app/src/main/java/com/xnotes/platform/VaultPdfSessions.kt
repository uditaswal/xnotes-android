package com.xnotes.platform

import android.content.Context
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns the process's private PDF workspace. No caller may share its paths or use them after
 * releasing its lease. Opening and cleanup perform disk IO.
 */
internal object VaultPdfSessions {
    private var workspace: VaultPdfWorkspace? = null
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Inspect and remove abandoned sessions without delaying the first frame. */
    fun start(context: Context) {
        val app = context.applicationContext
        io.launch { runCatching { initialize(app) } }
    }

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
