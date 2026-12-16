package com.xnotes.core.md

import com.xnotes.core.text.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbedsTest {
    private val note = """
        # Title

        Intro.

        ## Plan

        Step one.

        ### Detail

        Deep text.

        ## Other

        Elsewhere. ^para

        - item a ^item
          - child of a
        - item b

        ```
        ## Not a heading
        ```

        Quoted block
        over two lines
        ^quote
    """.trimIndent()

    @Test fun aFenceClosesOnlyOnABareRunAsLongAsItsOpening() {
        val text = "```\n```kotlin\n# inside\n```\n# Real\n````\n# also inside\n```\n````\n## After"
        assertEquals(listOf("Real" to 1, "After" to 2), Embeds.headingList(text))
    }

    @Test fun parsesTheFourForms() {
        assertEquals(Embeds.Ref("Note"), Embeds.parse("![[Note]]"))
        assertEquals(listOf("Plan"), Embeds.parse("![[Note#Plan]]")!!.headings)
        assertEquals("abc", Embeds.parse("![[Note#^abc]]")!!.block)
        val pdf = Embeds.parse("![[scan.pdf#page=3]]")!!
        assertEquals(Embeds.Kind.PDF, pdf.kind)
        assertEquals(3, pdf.page)
        assertEquals(Embeds.Kind.IMAGE, Embeds.parse("![[pic.PNG|300]]")!!.kind)
    }

    @Test fun onlyAWholeLineIsAnEmbed() {
        assertNull(Embeds.parse("see ![[Note]]"))
        assertNull(Embeds.parse("[[Note]]"))
        assertNull(Embeds.parse("![[]]"))
    }

    @Test fun aHeadingRunsToTheNextOfTheSameOrHigherLevel() {
        val text = Embeds.section(note, Embeds.Ref("n", headings = listOf("Plan")))!!
        assertTrue(text.startsWith("## Plan"))
        assertTrue("Deep text." in text)
        assertTrue("Elsewhere" !in text)
    }

    @Test fun aDeeperHeadingStopsAtTheNextSibling() {
        val text = Embeds.section(note, Embeds.Ref("n", headings = listOf("Plan", "Detail")))!!
        assertEquals("### Detail\n\nDeep text.", text)
    }

    @Test fun headingsInsideCodeFencesAreIgnored() {
        assertNull(Embeds.section(note, Embeds.Ref("n", headings = listOf("Not a heading"))))
        assertEquals(listOf("Title", "Plan", "Detail", "Other"), Embeds.headingList(note).map { it.first })
    }

    @Test fun aBlockIdNamesItsParagraph() {
        assertEquals("Elsewhere.", Embeds.section(note, Embeds.Ref("n", block = "para")))
    }

    @Test fun aBlockIdOnAListItemTakesItsChildren() {
        assertEquals("- item a\n  - child of a", Embeds.section(note, Embeds.Ref("n", block = "item")))
    }

    @Test fun aBlockIdOnItsOwnLineNamesTheBlockAbove() {
        assertEquals("Quoted block\nover two lines", Embeds.section(note, Embeds.Ref("n", block = "quote")))
    }

    @Test fun aMissingSectionIsNull() {
        assertNull(Embeds.section(note, Embeds.Ref("n", headings = listOf("Nope"))))
        assertNull(Embeds.section(note, Embeds.Ref("n", block = "nope")))
    }

    @Test fun theWholeNoteIsTheDefault() {
        assertNotNull(Embeds.section(note, Embeds.Ref("n")))
    }

    @Test fun aNoteAlreadyInTheTrailIsCutAsACycle() {
        assertEquals(Embeds.Cut.CYCLE, Embeds.cut(listOf("a", "b"), "a"))
        assertNull(Embeds.cut(listOf("a"), "b"))
        assertEquals(Embeds.Cut.CYCLE, Embeds.cut(listOf("note"), "sub/note"))
    }

    @Test fun nothingPastThreeDeepIsFollowed() {
        assertNull(Embeds.cut(listOf("host", "a", "b"), "c"))
        assertEquals(Embeds.Cut.DEPTH, Embeds.cut(listOf("host", "a", "b", "c"), "d"))
    }

    @Test fun exportWritesTheTextAndCutsCycles() {
        val notes = mapOf("a" to "Alpha\n\n![[b]]", "b" to "Bravo\n\n![[a]]")
        val out = Embeds.expand("Top\n\n![[a]]", listOf("host")) { notes[it.noteKey] }
        assertEquals("Top\n\nAlpha\n\nBravo\n\n*a*", out)
    }

    @Test fun theMarkdownFileKeepsTheSyntaxThroughTheFlow() {
        val source = "Before\n\n![[Plan notes#Step one]]\n\nAfter\n"
        val flow = com.xnotes.core.text.TextFlow().also { it.paragraphs.addAll(MarkdownParser.parse(source, portable = true)) }
        assertTrue(flow.paragraphs.any { it.plainText() == "![[Plan notes#Step one]]" })
        assertEquals(source, MarkdownWriter.write(flow))
    }
}
