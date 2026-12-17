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

/** Actions beside the PDF selection. Rows wrap to the available screen width. */
internal enum class PdfSelectionQuickAction { COMMENT, PASTE, PASTE_IMAGE, INSERT_IMAGE, STICKY }

internal fun pdfSelectionQuickRows(
    slots: Int,
    writable: Boolean,
    commentInline: Boolean,
    hasItems: Boolean,
    hasImage: Boolean,
    canAddSticky: Boolean,
): List<List<PdfSelectionQuickAction>> {
    if (!writable) return emptyList()
    val actions = buildList {
        if (!commentInline) add(PdfSelectionQuickAction.COMMENT)
        if (hasItems) add(PdfSelectionQuickAction.PASTE)
        if (hasImage) add(PdfSelectionQuickAction.PASTE_IMAGE)
        add(PdfSelectionQuickAction.INSERT_IMAGE)
        if (canAddSticky) add(PdfSelectionQuickAction.STICKY)
    }
    return actions.chunked(slots.coerceIn(1, PdfSelectionQuickAction.entries.size))
}
