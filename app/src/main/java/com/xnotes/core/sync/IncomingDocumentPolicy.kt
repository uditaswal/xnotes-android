package com.xnotes.core.sync

/** Whether a downloaded document can be placed under the local vault policy. */
object IncomingDocumentPolicy {
    /** Unknown local protection fails closed; an existing sealed note cannot become plaintext. */
    fun allows(incomingSealed: Boolean, existingSealed: Boolean?, exists: Boolean, lockedFolder: Boolean?): Boolean {
        if (lockedFolder == null) return false
        if (exists && existingSealed == null) return false
        if (!incomingSealed && (lockedFolder || existingSealed == true)) return false
        return true
    }
}
