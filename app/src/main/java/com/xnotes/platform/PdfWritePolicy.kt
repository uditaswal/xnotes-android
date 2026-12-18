package com.xnotes.platform

/** Ordinary PDF writers require a readable, unsealed target with no vault recovery pending. */
internal object PdfWritePolicy {
    fun allows(sealed: Boolean?, pendingVaultTransaction: Boolean?): Boolean =
        sealed == false && pendingVaultTransaction == false
}
