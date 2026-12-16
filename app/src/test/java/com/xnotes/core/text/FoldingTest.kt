package com.xnotes.core.text

import com.xnotes.core.md.MarkdownWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingTest {
    private fun heading(level: Int, text: String) = Paragraph(mutableListOf(Run(text)), headingLevel = level)
    private fun body(text: String) = Paragraph(mutableListOf(Run(text)))

    private val doc = listOf(
        heading(1, "A"), body("a1"), body("a2"),
        heading(2, "A.1"), body("b1"),
        heading(2, "A.2"), body("c1"),
        heading(1, "B"), body("d1"),
        heading(1, "C"),
    )

    @Test fun aHeadingFoldsUpToTheNextOneOfTheSameOrHigherLevel() {
        assertEquals(1..6, Folding.headingRange(doc, 0))
        assertEquals(4..4, Folding.headingRange(doc, 3))
        assertEquals(6..6, Folding.headingRange(doc, 5))
        assertEquals(8..8, Folding.headingRange(doc, 7))
    }

    @Test fun aHeadingWithNothingUnderItIsNotFoldable() {
        assertNull(Folding.headingRange(doc, 9))
        assertNull(Folding.headingRange(doc, 1))
        assertFalse(Folding.foldable(doc, 9))
        assertTrue(Folding.foldable(doc, 0))
    }

    @Test fun foldingAnOuterHeadingHidesTheInnerOnesToo() {
        val state = FoldState()
        state.setFolded(doc[0], true)
        val hidden = Folding.hidden(doc, state)!!
        assertEquals(listOf(false, true, true, true, true, true, true, false, false, false), hidden.toList())
    }

    @Test fun foldingAnInnerHeadingLeavesItsSiblingsOpen() {
        val state = FoldState()
        state.setFolded(doc[3], true)
        val hidden = Folding.hidden(doc, state)!!
        assertEquals(listOf(4), hidden.indices.filter { hidden[it] })
    }

    @Test fun nothingFoldedHidesNothing() {
        assertNull(Folding.hidden(doc, FoldState()))
    }

    @Test fun aLineMergedIntoAFoldedBodyIsRevealed() {
        // Backspace at the start of the line after a folded block joins it to the block's last, hidden paragraph.
        val paragraphs = mutableListOf(heading(2, "A"), body("a1"), body("after"))
        val state = FoldState()
        state.setFolded(paragraphs[0], true)
        assertEquals(1..2, Folding.headingRange(paragraphs, 0))
        paragraphs[1] = body("a1after")
        paragraphs.removeAt(2)
        val hidden = Folding.hidden(paragraphs, state)!!
        assertTrue(hidden[1])
        assertTrue(Folding.reveal(paragraphs, state, 1))
        assertFalse(state.isFolded(paragraphs[0]))
        assertNull(Folding.hidden(paragraphs, state))
    }

    @Test fun revealOpensEveryFoldThatHidesAParagraph() {
        val state = FoldState()
        state.setFolded(doc[0], true)
        state.setFolded(doc[3], true)
        assertTrue(Folding.reveal(doc, state, 4))
        assertFalse(state.isFolded(doc[0]))
        assertFalse(state.isFolded(doc[3]))
        assertFalse(Folding.reveal(doc, state, 4))
    }

    @Test fun aFoldedToggleHidesItsBodyAndRevealOpensIt() {
        val quote = FlowQuote(CalloutKind.NOTE, toggle = true, title = "More")
        val paras = listOf(body("before"), body("in").also { it.quote = quote }, body("after"))
        val state = FoldState()
        assertEquals(listOf(1), Folding.hidden(paras, state)!!.let { h -> h.indices.filter { h[it] } })
        assertTrue(Folding.reveal(paras, state, 1))
        assertNull(Folding.hidden(paras, state))
    }

    @Test fun aToggleBlockWritesAsObsidiansFoldableCallout() {
        val flow = TextFlow()
        val quote = FlowQuote(CalloutKind.NOTE, toggle = true, title = "Details")
        flow.paragraphs += body("hidden text").also { it.quote = quote }
        assertEquals("> [!note]- Details\n> hidden text\n", MarkdownWriter.write(flow))
    }

    @Test fun aToggleBlockSurvivesAWriteAndRead() {
        val source = "> [!note]- Details\n> hidden text\n"
        val read = MarkdownParser.parse(source, portable = true)
        val quote = read.single().quote!!
        assertTrue(quote.toggle)
        assertEquals("Details", quote.title)
        assertTrue(quote.startsFolded)
        assertEquals("hidden text", read.single().plainText())
        val flow = TextFlow().also { it.paragraphs.addAll(read) }
        assertEquals(source, MarkdownWriter.write(flow))
    }

    @Test fun aPlusAfterTheMarkerStartsOpen() {
        val quote = MarkdownParser.parse("> [!tip]+ Open one\n> text\n", portable = true).single().quote!!
        assertTrue(quote.toggle)
        assertFalse(quote.startsFolded)
        assertEquals(CalloutKind.TIP, quote.kind)
    }

    @Test fun anOrdinaryCalloutIsNotAToggle() {
        val quote = MarkdownParser.parse("> [!note]\n> text\n", portable = true).single().quote!!
        assertFalse(quote.toggle)
        assertNull(quote.title)
    }
}
