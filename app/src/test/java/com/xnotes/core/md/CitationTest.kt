package com.xnotes.core.md

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CitationTest {
    @Test fun tidyMendsHyphensAndCollapsesBreaks() {
        assertEquals("the contract was terminated early", Citation.tidy("the con-\ntract was\n terminated   early"))
    }

    @Test fun labelsFollowTheStyle() {
        assertNull(Citation.label(12, 4, Citation.Pinpoint.NONE))
        assertEquals("p. 12", Citation.label(12, 4, Citation.Pinpoint.PAGE))
        assertEquals("p. 12, para 4", Citation.label(12, 4, Citation.Pinpoint.PAGE_PARA))
        assertEquals("p. 12", Citation.label(12, null, Citation.Pinpoint.PAGE_PARA))
    }

    @Test fun paragraphsAreCountedByBlankLines() {
        val text = "one\nstill one\n\ntwo\n\nthree"
        assertEquals(1, Citation.paragraphAt(text, 0))
        assertEquals(2, Citation.paragraphAt(text, text.indexOf("two")))
        assertEquals(3, Citation.paragraphAt(text, text.indexOf("three")))
        assertNull(Citation.paragraphAt("no breaks\nhere", 3))
    }

    @Test fun quoteBlockHasTheLinkThatPageLinkParses() {
        val block = Citation.quoteBlock("a  quoted\nline", "file.pdf", 12, 4, Citation.Pinpoint.PAGE_PARA)
        assertEquals("> a quoted line\n>\n> — [[file.pdf#page=12|p. 12, para 4]]\n\n", block)
        val inside = Regex("""\[\[(.*?)]]""").find(block)!!.groupValues[1]
        val ref = Citation.parsePage(inside)!!
        assertEquals("file.pdf", ref.target)
        assertEquals(12, ref.page)
    }

    @Test fun withoutALabelTheLinkShowsItsAddress() {
        assertEquals("— [[a.pdf#page=3]]", Citation.citation("a.pdf", 3, style = Citation.Pinpoint.NONE))
    }

    @Test fun aMarkRidesInTheAddress() {
        assertEquals("— [[a.pdf#page=3&mark=m1|p. 3]]", Citation.citation("a.pdf", 3, mark = "m1"))
    }

    @Test fun imageBlockCitesToo() {
        val block = Citation.imageBlock("img/snip.png", "a.pdf", 5)
        assertEquals(true, block.contains("(img/snip.png)") && block.trimEnd().endsWith("[[a.pdf#page=5|p. 5]]"))
    }

    @Test fun quoteBlockKeepsLinkBracketsAndMarkersAsWords() {
        val block = Citation.quoteBlock("# see [[Other]] now", "file.pdf", 1)
        assertTrue(block, block.startsWith("> \\# see \\[\\[Other\\]\\] now\n"))
    }
}
