package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Notices that a note changed on disk behind the app's back, as a sync app does when another
 * device's edit arrives.
 *
 * The note's modified time and size are stamped when it is read and again after each save; asking
 * later compares the file's current pair with the stamp. Only the document's own metadata is
 * queried, so a check costs one cursor read and no file bytes.
 */
class ExternalChange(private val context: Context) {
    private data class Stamp(val modified: Long, val size: Long)

    private val stamps = HashMap<String, Stamp>()

    /** Remember how [uri] looks now, as the version the app holds. */
    fun stamp(uri: String) {
        val now = current(uri) ?: return
        synchronized(stamps) { stamps[uri] = now }
    }

    /** True when [uri] was stamped and its file has since changed. */
    fun changed(uri: String): Boolean {
        val before = synchronized(stamps) { stamps[uri] } ?: return false
        val now = current(uri) ?: return false
        return now != before
    }

    fun forget(uri: String) {
        synchronized(stamps) { stamps.remove(uri) }
    }

    private fun current(uri: String): Stamp? = runCatching {
        context.contentResolver.query(
            Uri.parse(uri),
            arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE),
            null, null, null,
        )?.use { c -> if (c.moveToFirst()) Stamp(c.getLong(0), c.getLong(1)) else null }
    }.getOrNull()
}
