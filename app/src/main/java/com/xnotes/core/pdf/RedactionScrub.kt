package com.xnotes.core.pdf

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CommentThread
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.StickyItem
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.displayRects

/**
 * What a redaction takes out of the note layer over a PDF page.
 *
 * The engine removes the glyphs from the PDF, but a highlight keeps the words it marks, a comment
 * keeps its quote, and a text box or sticky over the area may repeat them. All of these are saved
 * with the PDF, so they go too: otherwise the text "removed for good" could be read back out of
 * the file the user sends.
 */
object RedactionScrub {

    /** The boxes, in the page's display points (top-left origin), of user-space [areas] (`[x0, y0, x1, y1]`) seen through [geometry]. */
    fun displayRects(areas: List<DoubleArray>, geometry: PdfPageGeometry): List<Rect> = areas.map { r ->
        val ps = listOf(
            geometry.toDisplay(r[0], r[1]), geometry.toDisplay(r[2], r[1]),
            geometry.toDisplay(r[2], r[3]), geometry.toDisplay(r[0], r[3]),
        )
        val l = ps.minOf { it.x }
        val t = ps.minOf { it.y }
        Rect(l, t, ps.maxOf { it.x } - l, ps.maxOf { it.y } - t)
    }

    /**
     * Takes off [page] every markup, comment thread, text box, sticky and picture that touches one
     * of [areas] (display points), where the page's pixels are [pxPerPt] a point. Returns how many
     * marks and items went.
     */
    fun scrub(page: Page, areas: List<Rect>, pxPerPt: Double): Int {
        if (areas.isEmpty()) return 0
        val keptMarkups = page.markups.filterNot { m ->
            m.quads.any { q ->
                val box = Rect(q.left.toDouble(), q.top.toDouble(), (q.right - q.left).toDouble(), (q.bottom - q.top).toDouble())
                areas.any { it.intersects(box) }
            }
        }
        val removed = page.markups.size - keptMarkups.size
        if (removed > 0) page.markups = keptMarkups
        val onPage = areas.flatMap { a ->
            page.displayRects(Rect(a.x * pxPerPt, a.y * pxPerPt, a.w * pxPerPt, a.h * pxPerPt))
        }
        val before = page.items.size
        page.items.removeAll { item ->
            when (item) {
                is CommentThread -> onPage.any { r -> r.contains(item.anchor) || item.target?.let { r.intersects(it) } == true }
                is TextItem, is StickyItem, is ImageItem -> onPage.any { it.intersects(item.bounds()) }
                else -> false
            }
        }
        return removed + before - page.items.size
    }
}
