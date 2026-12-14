package com.xnotes.core.text

import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.md.MarkdownSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypedNoteLayoutTest {
    private val layout = FlowLayout(FakeTextMeasurer())

    @Test fun tenThousandLinesHaveOneContinuousFrameAndCanReachTheEnd() {
        val flow = TextFlow().apply {
            repeat(10_000) { i ->
                paragraphs.add(Paragraph(mutableListOf(Run("Line ${i + 1}"))).apply {
                    breakBefore = i == 5000
                })
            }
        }
        val frame = layout.layoutPageless(flow, width = 400.0, dpi = 150)
        val page = frame.pages.single()
        assertEquals(0, frame.extraPagesNeeded)
        assertEquals(10_000, page.lines.size)
        assertEquals(0.0, page.contentRect.top, 0.0)
        assertTrue(page.breaks.isEmpty())
        assertEquals(page.lines[4999].bottom, page.lines[5000].top, 0.0)
        val (index, rect) = requireNotNull(frame.caretRect(flow.endPos()))
        assertEquals(0, index)
        assertEquals(page.contentRect.bottom, rect.bottom, 0.001)

        val visible = requireNotNull(page.paintBands).lines.visible(rect.top, rect.bottom).toList()
        assertTrue(visible.size <= 2)
        assertEquals(9999, visible.last().paraIndex)
    }

    @Test fun reflowPreservesMarkdownBytesAndInteractiveGeometry() {
        val text = listOf(
            "---", "title: Hearing", "xnotes: { paper-style: ruled }", "---",
            "# Draft", "", "- [ ] Review **notes** for [[Jane]]", "", "\\pagebreak", "",
            "| A | B |", "| --- | --- |", "| x | y |", "",
            "`code` and ==highlight==", "",
        ).joinToString("\r\n")
        val source = MarkdownSource(text)
        val flow = source.flow()
        val frame = layout.layoutPageless(flow, width = 300.0, dpi = 150)
        val page = frame.pages.single()
        val checkbox = page.lines.first { it.marker?.kind == ListKind.CHECK }
        val hit = frame.hitTest(0, requireNotNull(checkbox.marker).rect.center) as FlowHit.Checkbox
        assertEquals(checkbox.paraIndex, hit.paraIndex)
        assertNotNull(frame.tableCellAt(0, page.tables.single().rect.center))
        assertEquals(text, source.render(flow))
    }

    @Test fun countsWordsWithInternalApostrophesAndHyphens() {
        val flow = MarkdownSource("# Today\n\n- [ ] Review café-owner’s notes\n").flow()
        assertEquals(4, typedNoteWordCount(flow))
    }

    @Test fun bandsFindLinesFromOverlappingTableColumns() {
        data class Line(val name: String, val top: Double, val bottom: Double)
        val band = FlowBand(
            listOf(Line("tall", 0.0, 12.0), Line("above", 2.0, 4.0), Line("in view", 9.0, 10.0)),
            Line::top, Line::bottom,
        )
        assertEquals(listOf("tall", "in view"), band.visible(9.0, 10.0).map { it.name }.toList())
    }
}
