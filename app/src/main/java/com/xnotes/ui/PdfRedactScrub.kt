package com.xnotes.ui

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Document
import com.xnotes.core.pdf.RedactionScrub

/**
 * The display-map keys of the note pages that show PDF page [pdfPage], each with user-space
 * [areas] in that page's display points. Waits on the PDF, so not on the main thread.
 */
internal fun Editor.redactedDisplayAreas(keys: List<Int>, areas: List<DoubleArray>): Map<Int, List<Rect>> {
    val source = ocrSource ?: return emptyMap()
    if (areas.isEmpty()) return emptyMap()
    return keys.mapNotNull { key -> source.pageGeometry(key)?.let { key to RedactionScrub.displayRects(areas, it) } }.toMap()
}

/** The display-map keys of [doc]'s note pages that show PDF page [pdfPage]. Main thread. */
internal fun redactedPageKeys(doc: Document, pdfPage: Int): List<Int> =
    doc.pages.filter { it.pdfPage == pdfPage }.mapNotNull { it.pdfKey }.distinct()

/**
 * Takes the marks, comments, text boxes, stickies and pictures over the redacted [areas] (by
 * display-map key) off [doc]'s pages, and clears the undo history: an earlier step could put a
 * removed mark back, and the old PDF steps point at the file from before. Main thread.
 */
internal fun Editor.scrubRedacted(doc: Document, areas: Map<Int, List<Rect>>) {
    val pxPerPt = doc.dpi / 72.0
    for (page in doc.pages) {
        val key = page.pdfKey ?: continue
        val mine = areas[key] ?: continue
        RedactionScrub.scrub(page, mine, pxPerPt)
    }
    history.clear()
}
