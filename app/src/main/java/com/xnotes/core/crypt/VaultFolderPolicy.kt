package com.xnotes.core.crypt

import com.xnotes.core.util.DocumentKind

/** Rules for files entering a folder whose contents must stay sealed. */
internal object VaultFolderPolicy {
    /** Raw transfers may carry documents only when their bytes already belong to this vault. */
    fun allowsTransfer(name: String, folder: Boolean, sameVault: Boolean, sealed: Boolean?): Boolean {
        if (folder) return false
        if (DocumentKind.ofName(name) == null) return true
        return sameVault && sealed == true
    }

    /** A folder cannot be marked while it contains a readable PDF. */
    fun allowsPdfInFolder(sealed: Boolean?): Boolean = sealed == true
}
