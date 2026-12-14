package com.xnotes.core.text

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteOutlineTest {
    private fun para(text: String, level: Int = 0) = Paragraph(mutableListOf(Run(text)), headingLevel = level)

    @Test fun listsHeadingsInOrderWithTheirParagraphIndex() {
        val outline = NoteOutline.of(listOf(para("Intro", 1), para("body"), para("Facts", 2), para("More facts", 2), para("Law", 1)))
        assertEquals(listOf(0 to 1, 2 to 2, 3 to 2, 4 to 1), outline.map { it.paragraph to it.level })
        assertEquals("Facts", outline[1].title)
    }

    @Test fun emptyHeadingsAndBodyTextAreLeftOut() {
        assertEquals(emptyList<OutlineHeading>(), NoteOutline.of(listOf(para("   ", 2), para("just text"))))
    }

    @Test fun whitespaceInATitleCollapses() {
        assertEquals("A B", NoteOutline.of(listOf(para("  A \t B  ", 1))).single().title)
    }
}
