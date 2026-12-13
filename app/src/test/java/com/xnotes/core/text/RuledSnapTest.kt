package com.xnotes.core.text

import com.xnotes.core.FakeTextMeasurer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuledSnapTest {
    private val layout = FlowLayout(FakeTextMeasurer())

    @Test
    fun roundsFromThePaperOriginInBoxCoordinates() {
        val snap = RuledSnap(24.0, origin = -9.0)
        assertEquals(15.0, snap.baseline(0.0, 12.0), 1e-9)
        assertEquals(-9.0, snap.atOrAfter(-10.0), 1e-9)
        assertEquals(48.0, snap.roundHeight(25.0), 1e-9)
    }

    @Test
    fun alignsWrappedTextAndHeadingsOnEachPagesRuling() {
        val flow = TextFlow().apply {
            margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
            paragraphs.add(Paragraph(mutableListOf(Run("Heading")), headingLevel = 1))
            paragraphs.add(Paragraph(mutableListOf(Run("short words ".repeat(20)))))
        }
        val boxes = listOf(PageBox(120.0, 130.0, RuledSnap(24.0)), PageBox(200.0, 500.0, RuledSnap(36.0, 3.0)))
        val frame = layout.layout(flow, boxes, 150)
        assertTrue(frame.pages.all { it.lines.isNotEmpty() })
        for ((index, page) in frame.pages.withIndex()) {
            val ruling = boxes[index].ruling!!
            for (line in page.lines) assertEquals(line.baseline, ruling.atOrAfter(line.baseline), 1e-8)
            for ((a, b) in page.lines.zipWithNext()) {
                assertTrue(b.baseline > a.baseline)
                assertTrue(b.top >= a.bottom - 1e-8)
            }
        }
        flow.snapToRuling = false
        val free = layout.layout(flow, boxes, 150)
        val plain = layout.layout(flow, boxes.map { it.copy(ruling = null) }, 150)
        assertEquals(plain.lines.map { it.second.baseline }, free.lines.map { it.second.baseline })
    }

    @Test
    fun tableRowsAndCellBaselinesUseWholeSteps() {
        val flow = TextFlow().apply { margins = FlowMargins(0.0, 0.0, 0.0, 0.0) }
        TableEditor(flow).insertTable(FlowPos.START, 2, 2, TableStyle())
        val ruling = RuledSnap(24.0)
        val frame = layout.layout(flow, listOf(PageBox(300.0, 500.0, ruling)), 150)
        val page = frame.pages.single()
        for (line in page.lines) assertEquals(line.baseline, ruling.atOrAfter(line.baseline), 1e-8)
        val rows = page.tables.single().rows
        assertEquals(2, rows.size)
        for (row in rows) {
            assertEquals(row.top, ruling.atOrAfter(row.top), 1e-8)
            assertEquals(row.bottom - row.top, ruling.roundHeight(row.bottom - row.top), 1e-8)
        }
    }

    @Test
    fun tapBelowTextCountsRulingSlots() {
        val flow = TextFlow().apply {
            margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
            paragraphs.add(Paragraph(mutableListOf(Run("first"))))
        }
        val frame = layout.layout(flow, listOf(PageBox(400.0, 500.0, RuledSnap(48.0))), 150)
        assertEquals(2, frame.emptyLinesToReach(0, 144.0, layout.defaultSlotHeight(flow)))
    }
}
