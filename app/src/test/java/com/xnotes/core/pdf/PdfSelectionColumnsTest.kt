package com.xnotes.core.pdf

import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Rgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionColumnsTest {
    // PDFium may emit each row of a two-column CV before moving to the next row.
    private val page = FakePageText()
        .line("left1", 0f, 0f).line("right1", 100f, 0f)
        .line("left2", 0f, 14f).line("right2", 100f, 14f)
        .line("left3", 0f, 28f).line("right3", 100f, 28f).build()

    private fun indexOf(c: Char, occurrence: Int): Int =
        (0 until page.length).filter { page.codepoint(it) == c.code }.let { it[occurrence] }

    @Test fun draggingDownOneColumnCopiesAndMarksOnlyThatColumn() {
        val start = indexOf('l', 0)
        val end = indexOf('l', 2) + 5
        val selection = TextSelection.between(TextPos(0, end), TextPos(0, start))
        assertEquals("left1\nleft2\nleft3", selection.text { page })
        val boxes = listOf(
            TextQuad(0f, 0f, 30f, 12f, 0),
            TextQuad(0f, 14f, 30f, 26f, 0),
            TextQuad(0f, 28f, 30f, 40f, 0),
        )
        assertEquals(boxes, selection.quads(0, page))
        val mark = Markups.of(selection, { page }, MarkupType.HIGHLIGHT, Rgba(1, 2, 3, 255), 0.5, 0L).single().second
        assertEquals(boxes, mark.quads)
        assertEquals("left1\nleft2\nleft3", mark.text)
    }

    @Test fun partialRightColumnKeepsTheDraggedBoundaries() {
        val start = indexOf('r', 0) + 2
        val end = indexOf('r', 2) + 4
        val selection = TextSelection(TextPos(0, start), TextPos(0, end))
        assertEquals("ght1\nright2\nrigh", selection.text { page })
        assertTrue(selection.quads(0, page).all { it.left >= 100f })
    }

    @Test fun aDragAcrossColumnsKeepsTheOriginalSequence() {
        val selection = TextSelection(TextPos(0, 0), TextPos(0, indexOf('r', 2) + 6))
        assertEquals(page.text(), selection.text { page })
    }

    @Test fun ordinaryWideParagraphsKeepTheirText() {
        val paragraph = FakePageText().line("one long paragraph", 0f, 0f)
            .line("another paragraph", 0f, 14f).build()
        val selection = TextSelection(TextPos(0, 0), TextPos(0, paragraph.length))
        assertEquals(paragraph.text(), selection.text { paragraph })
    }
}
