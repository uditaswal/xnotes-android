package com.xnotes.core.scan

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanDraftTest {
    private val quad = ScanQuad.full(0.05)

    private fun three(): ScanDraft = ScanDraft().add("a.jpg", quad).add("b.jpg", quad).add("c.jpg", quad)

    @Test fun pagesKeepTheirOrderAndGetOwnIds() {
        val draft = three()
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), draft.pages.map { it.file })
        assertEquals(3, draft.pages.map { it.id }.toSet().size)
    }

    @Test fun movingAPageReordersTheRest() {
        val draft = three()
        val a = draft.pages[0].id
        assertEquals(listOf("b.jpg", "c.jpg", "a.jpg"), draft.move(a, 2).pages.map { it.file })
        assertEquals(listOf("c.jpg", "a.jpg", "b.jpg"), draft.move(draft.pages[2].id, 0).pages.map { it.file })
        assertEquals(draft, draft.move(999, 0))
        assertEquals(listOf("b.jpg", "c.jpg", "a.jpg"), draft.move(a, 50).pages.map { it.file })
    }

    @Test fun removingAndRotatingTouchOnlyThatPage() {
        val draft = three()
        val b = draft.pages[1].id
        assertEquals(listOf("a.jpg", "c.jpg"), draft.remove(b).pages.map { it.file })
        val turned = draft.rotate(b, 1).rotate(b, 1).rotate(b, -3)
        assertEquals(3, turned.page(b)!!.turns)
        assertEquals(0, turned.pages[0].turns)
    }

    @Test fun aNewPageIsTonedLikeTheLastOne() {
        val draft = ScanDraft().add("a.jpg", quad).let { it.withFilter(it.pages[0].id, ScanFilter.DOCUMENT) }.add("b.jpg", quad)
        assertEquals(ScanFilter.DOCUMENT, draft.pages[1].filter)
        assertTrue(draft.withFilterAll(ScanFilter.GREYSCALE).pages.all { it.filter == ScanFilter.GREYSCALE })
    }

    @Test fun cornersCanBeReplaced() {
        val draft = three()
        val moved = quad.withCorner(0, ScanPoint(0.2, 0.2))
        assertEquals(moved, draft.withCorners(draft.pages[0].id, moved).pages[0].corners)
    }

    @Test fun aPageIsPlacedUprightOrSidewaysAndCentred() {
        val tall = ScanLayout.place(1000, 1500, ScanPaper.A4)
        assertEquals(595.0, tall.pageWidth, 0.0)
        assertEquals(842.0, tall.pageHeight, 0.0)
        assertEquals(tall.left, (595.0 - tall.width) / 2, 1e-9)
        assertTrue(tall.width <= 595.0 && tall.height <= 842.0)
        val wide = ScanLayout.place(1500, 1000, ScanPaper.LETTER)
        assertEquals(792.0, wide.pageWidth, 0.0)
        assertEquals(612.0, wide.pageHeight, 0.0)
        // Shape is kept.
        assertEquals(1.5, wide.width / wide.height, 1e-9)
    }

    @Test fun theTitleHasNoColon() {
        val title = ScanLayout.title(1_765_800_600_000L, ZoneOffset.UTC)
        assertTrue(title, title.startsWith("Scan 20"))
        assertTrue(title, !title.contains(':'))
    }
}
