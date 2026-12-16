package com.xnotes.core.pdf

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CommentThread
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.StickyItem
import com.xnotes.core.model.TextMarkup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactionScrubTest {

    private fun markup(left: Float, top: Float, right: Float, bottom: Float, text: String) = TextMarkup(
        TextMarkup.newId(), MarkupType.HIGHLIGHT, Rgba(255, 230, 0, 255), 0.5,
        listOf(TextQuad(left, top, right, bottom, 0)), text, null, 0L, 0L,
    )

    @Test
    fun aRedactedAreaTakesTheMarksAndNotesOverIt() {
        val page = Page(1224.0, 1584.0, pdfPage = 0)
        val secret = markup(100f, 100f, 200f, 112f, "secret")
        val other = markup(100f, 400f, 200f, 412f, "other")
        page.markups = listOf(secret, other)
        // Page pixels are twice the points here (144 dpi).
        val comment = CommentThread(Pt(10.0, 210.0), target = Rect(200.0, 200.0, 200.0, 24.0), quote = "secret")
        val stickyOver = StickyItem(Pt(300.0, 210.0))
        val stickyAway = StickyItem(Pt(300.0, 1000.0))
        page.items += listOf(comment, stickyOver, stickyAway)

        val removed = RedactionScrub.scrub(page, listOf(Rect(90.0, 95.0, 120.0, 20.0)), 2.0)

        assertEquals(3, removed)
        assertEquals(listOf(other), page.markups)
        assertEquals(1, page.items.size)
        assertSame(stickyAway, page.items[0])
    }

    @Test
    fun noAreasLeaveThePageAlone() {
        val page = Page(612.0, 792.0, pdfPage = 0)
        page.markups = listOf(markup(0f, 0f, 10f, 10f, "a"))
        assertEquals(0, RedactionScrub.scrub(page, emptyList(), 1.0))
        assertEquals(1, page.markups.size)
    }

    @Test
    fun userSpaceAreasTurnIntoTopLeftDisplayBoxes() {
        val g = PdfPageGeometry.of(0.0, 0.0, 612.0, 792.0, 0)
        val r = RedactionScrub.displayRects(listOf(doubleArrayOf(100.0, 680.0, 200.0, 692.0)), g).single()
        assertEquals(100.0, r.left, 1e-9)
        assertEquals(100.0, r.top, 1e-9)
        assertEquals(200.0, r.right, 1e-9)
        assertTrue(r.bottom > r.top)
    }
}
