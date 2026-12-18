package com.xnotes.platform

/** PDF writers require a readable, unsealed target. Unknown provider state fails closed. */
internal object PdfWritePolicy {
    fun allows(sealed: Boolean?): Boolean = sealed == false
}
