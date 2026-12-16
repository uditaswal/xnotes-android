package com.xnotes.core.pdf

import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.CommentContent
import com.xnotes.core.model.CommentMessage
import com.xnotes.core.model.CommentThread
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.pdf.AnnotationSummary.Entry
import com.xnotes.core.pdf.AnnotationSummary.Group
import com.xnotes.core.pdf.AnnotationSummary.Kind
import com.xnotes.core.pdf.AnnotationSummary.Options
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationSummaryTest {
    private fun highlight(id: String, text: String, color: Rgba, top: Float = 10f, note: String? = null) =
        TextMarkup(id, MarkupType.HIGHLIGHT, color, 0.4, listOf(TextQuad(5f, top, 50f, top + 10f, 0)), text, note, 1L, 1L)

    private val yellow = Rgba(255, 235, 59)
    private val green = Rgba(100, 220, 90)

    private fun pages(): List<Page> {
        val one = Page(600.0, 800.0).apply {
            markups = listOf(highlight("h2", "second line", green, top = 200f), highlight("h1", "first line", yellow, note = "check this"))
            items.add(StickyItem(Pt(10.0, 100.0), id = "s1", content = StickyContent("Ask the client")))
        }
        val two = Page(600.0, 800.0).apply {
            items.add(CommentThread(Pt(5.0, 5.0), quote = "clause", id = "c1", content = CommentContent(listOf(CommentMessage("Ann", 1L, "Is this final?")))))
        }
        return listOf(one, two)
    }

    @Test fun gathersMarksInReadingOrder() {
        val e = AnnotationSummary.entries(pages())
        assertEquals(listOf("h1", "s1", "h2", "c1"), e.map { it.id })
        assertEquals(listOf(1, 1, 1, 2), e.map { it.page })
        assertEquals(listOf("Yellow", "Yellow", "Green", "Comments"), e.map { it.colour })
        assertEquals("Ann: Is this final?", e.last().text)
    }

    @Test fun numbersPagesAsTheNoteShowsThemNotByTheSourcePdf() {
        // A blank page inserted before source page 0: that page is the note's second.
        val blank = Page(600.0, 800.0)
        val p = Page(600.0, 800.0, pdfPage = 0).apply { markups = listOf(highlight("h", "x", yellow)) }
        assertEquals(2, AnnotationSummary.entries(listOf(blank, p)).single().page)
    }

    @Test fun groupsByPageWithALinkOnEveryEntry() {
        val text = AnnotationSummary.write(null, AnnotationSummary.entries(pages()), "Case.pdf", "Case – notes")
        val lines = text.lines()
        assertEquals("# Case – notes", lines[0])
        assertTrue(lines.indexOf("## Page 1") in 1 until lines.indexOf("## Page 2"))
        assertTrue("> first line" in lines)
        assertTrue("> Note: check this" in lines)
        assertTrue("> *Yellow highlight* — [[Case.pdf#page=1&mark=h1|p. 1]]" in lines)
        assertTrue("> *Yellow sticky* — [[Case.pdf#page=1&mark=s1|p. 1]]" in lines)
        assertTrue("> *Comment* — [[Case.pdf#page=2&mark=c1|p. 2]]" in lines)
        assertTrue(text.indexOf("first line") < text.indexOf("second line"))
        assertEquals(listOf("h1", "s1", "h2", "c1"), AnnotationSummary.idsIn(text))
    }

    @Test fun groupsByColour() {
        val text = AnnotationSummary.write(null, AnnotationSummary.entries(pages()), "Case.pdf", "T", Options(Group.COLOUR))
        val order = listOf("## Colour: Yellow", "## Colour: Green", "## Colour: Comments").map { text.indexOf(it) }
        assertTrue(order.all { it >= 0 })
        assertEquals(order.sorted(), order)
        assertFalse("## Page" in text)
    }

    @Test fun highlightsOnlyLeavesTheRestOut() {
        val text = AnnotationSummary.write(null, AnnotationSummary.entries(pages()), "Case.pdf", "T", Options(highlightsOnly = true))
        assertEquals(listOf("h1", "h2"), AnnotationSummary.idsIn(text))
    }

    @Test fun inkIsOneLinePerPage() {
        val e = listOf(Entry(AnnotationSummary.inkId(3), Kind.INK, 3, "Drawings", ""))
        val text = AnnotationSummary.write(null, e, "Case.pdf", "T")
        assertTrue("> Drawing on page 3 — [[Case.pdf#page=3&mark=ink-3|p. 3]]" in text.lines())
    }

    @Test fun aSecondRunChangesNothing() {
        val entries = AnnotationSummary.entries(pages())
        val first = AnnotationSummary.write(null, entries, "Case.pdf", "T")
        assertEquals(first, AnnotationSummary.write(first, entries, "Case.pdf", "T"))
        val byColour = AnnotationSummary.write(null, entries, "Case.pdf", "T", Options(Group.COLOUR))
        assertEquals(byColour, AnnotationSummary.write(byColour, entries, "Case.pdf", "T", Options(Group.COLOUR)))
    }

    @Test fun aRunAfterEditsUpdatesInPlaceAndKeepsWhatTheUserTyped() {
        val entries = AnnotationSummary.entries(pages())
        val first = AnnotationSummary.write(null, entries, "Case.pdf", "T")
        val typed = first.replace("## Page 2", "My own thoughts on the rest.\n\n## Page 2")
        val edited = pages().also { p ->
            p[0].markups = listOf(highlight("h1", "first line reworded", yellow), highlight("h2", "second line", green, top = 200f))
            p[0].items.clear()
            p[1].items.clear()
            p[1].markups = listOf(highlight("h3", "late find", green))
        }
        val second = AnnotationSummary.write(typed, AnnotationSummary.entries(edited), "Case.pdf", "T")
        assertTrue("My own thoughts on the rest." in second)
        assertTrue("first line reworded" in second)
        assertFalse("check this" in second)
        assertFalse("Ask the client" in second)
        assertFalse("c1" in AnnotationSummary.idsIn(second))
        assertEquals(listOf("h1", "h2", "h3"), AnnotationSummary.idsIn(second))
        assertEquals(1, Regex("mark=h1\\|").findAll(second).count())
        assertEquals(second, AnnotationSummary.write(second, AnnotationSummary.entries(edited), "Case.pdf", "T"))
    }

    @Test fun aNewPageGetsItsHeadingInOrder() {
        val one = listOf(Entry("a", Kind.HIGHLIGHT, 1, "Yellow", "one"), Entry("c", Kind.HIGHLIGHT, 5, "Yellow", "five"))
        val text = AnnotationSummary.write(null, one, "Case.pdf", "T")
        val more = one + Entry("b", Kind.HIGHLIGHT, 3, "Yellow", "three")
        val next = AnnotationSummary.write(text, more, "Case.pdf", "T")
        assertEquals(AnnotationSummary.write(null, more, "Case.pdf", "T"), next)
    }

    @Test fun textCannotBecomeALinkOfItsOwn() {
        val e = listOf(Entry("a", Kind.HIGHLIGHT, 1, "Yellow", "see [[Other]] now"))
        val text = AnnotationSummary.write(null, e, "Case.pdf", "T")
        assertFalse("[[Other]]" in text)
        assertEquals(listOf("a"), AnnotationSummary.idsIn(text))
    }

    @Test fun changingGroupingPreservesTheUsersOwnLinksAndOtherDocuments() {
        val marks = listOf(Entry("a", Kind.HIGHLIGHT, 1, "Yellow", "one"))
        val personal = "> Personal quote [[Case.pdf#page=1&mark=a|p. 1]]"
        val other = "> *Comment* — [[Other.pdf#page=2&mark=x|p. 2]]"
        val first = AnnotationSummary.write(null, marks, "Case.pdf", "T") + "\n$personal\n\n$other\n"
        val next = AnnotationSummary.write(first, marks, "Case.pdf", "T", Options(Group.COLOUR))
        assertTrue(personal in next && other in next)
        assertTrue(next.indexOf("## Colour: Yellow") >= 0)
        assertTrue(next.indexOf("> one") > next.indexOf("## Colour: Yellow"))
        val cleared = AnnotationSummary.write(next, emptyList(), "Case.pdf", "T")
        assertTrue(personal in cleared && other in cleared)
        assertFalse("> one" in cleared)
    }

    @Test fun namesColoursByHue() {
        assertEquals("Yellow", AnnotationSummary.colourName(Rgba(255, 235, 59)))
        assertEquals("Green", AnnotationSummary.colourName(Rgba(80, 200, 90)))
        assertEquals("Blue", AnnotationSummary.colourName(Rgba(40, 100, 230)))
        assertEquals("Pink", AnnotationSummary.colourName(Rgba(240, 100, 180)))
        assertEquals("Red", AnnotationSummary.colourName(Rgba(230, 30, 30)))
        assertEquals("Grey", AnnotationSummary.colourName(Rgba(128, 128, 128)))
    }
}
