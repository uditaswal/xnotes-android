package com.xnotes.core.pdf

/** Keeps every PDF text action reachable even when the selection bar has little room. */
internal data class PdfSelectionBarLayout(
    val copyInline: Boolean,
    val quoteInline: Boolean,
    val detailsInline: Boolean,
    val inlineMarks: Int,
    val overflow: Boolean,
) {
    fun iconCount(writable: Boolean): Int =
        (if (copyInline) 1 else 0) + (if (quoteInline) 1 else 0) +
            (if (detailsInline) if (writable) 2 else 1 else 0) + inlineMarks + (if (overflow) 1 else 0)

    companion object {
        fun fit(slots: Int, marks: Int, writable: Boolean, externalActions: Boolean): PdfSelectionBarLayout {
            val full = PdfSelectionBarLayout(true, true, true, marks, externalActions)
            if (slots >= full.iconCount(writable)) return full
            val afterOverflow = (slots - 1).coerceAtLeast(0)
            val inlineMarks = (afterOverflow - 2).coerceIn(0, marks)
            return PdfSelectionBarLayout(afterOverflow >= 1, afterOverflow >= 2, false, inlineMarks, true)
        }
    }
}
