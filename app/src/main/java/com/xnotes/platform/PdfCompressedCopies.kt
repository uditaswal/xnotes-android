package com.xnotes.platform

import android.content.Context
import java.io.File

/**
 * The smaller copies Compress made, known by content hash.
 *
 * A compressed copy is rewritten whole, so it no longer reads as an xnotes PDF, yet it still carries
 * the note. Opening it would ask which version to keep, as for a PDF another app rewrote. A copy
 * whose bytes are exactly what Compress wrote has nothing to choose between, so it opens as ours.
 */
internal object PdfCompressedCopies {
    private const val PREFS = "pdf_compressed_copies"
    private const val KEY = "hashes"
    private const val MAX = 64

    /** Records [file], a copy Compress just wrote. IO. */
    fun remember(context: Context, file: File) {
        val hash = runCatching { PdfPageOps.contentHash(file) }.getOrNull() ?: return
        synchronized(this) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val known = prefs.getString(KEY, "").orEmpty().split(',').filter { it.isNotEmpty() && it != hash }
            prefs.edit().putString(KEY, (known + hash).takeLast(MAX).joinToString(",")).apply()
        }
    }

    /** Whether [file] is, byte for byte, a copy Compress wrote. IO. */
    fun isOurs(context: Context, file: File): Boolean {
        val known = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        if (known.isEmpty()) return false
        val hash = runCatching { PdfPageOps.contentHash(file) }.getOrNull() ?: return false
        return known.split(',').contains(hash)
    }
}
