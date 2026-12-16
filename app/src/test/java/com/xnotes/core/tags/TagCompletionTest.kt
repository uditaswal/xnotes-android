package com.xnotes.core.tags

import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TextFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagCompletionTest {
    private fun flow(vararg text: String) = TextFlow().also { f ->
        text.forEach { t -> f.paragraphs.add(Paragraph(mutableListOf(Run(t)))) }
    }

    @Test fun opensAfterAHashAtAWordStart() {
        val query = TagCompletion.queryAt(flow("call #cli"), FlowPos(0, 9))!!
        assertEquals("cli", query.text)
        assertEquals(5, query.hash)
        assertEquals(6, query.range.start.offset)
    }

    @Test fun suggestionReplacesTheWholeTagWhileRankingUsesTheCaretPrefix() {
        val f = flow("#r3testzzz, #other")
        val query = TagCompletion.queryAt(f, FlowPos(0, 7))!!
        assertEquals("r3test", query.text)
        assertEquals(10, query.range.end.offset)

        TagCompletion.replace(f, query, "r3testing")

        assertEquals("#r3testing, #other", f.paragraphs.single().plainText())
    }

    @Test fun suggestionReplacesTheRemainingSuffixAndKeepsPunctuation() {
        val f = flow("#r3teste. #next")
        val query = TagCompletion.queryAt(f, FlowPos(0, 7))!!
        assertEquals("r3test", query.text)

        TagCompletion.replace(f, query, "r3testing")

        assertEquals("#r3testing. #next", f.paragraphs.single().plainText())
    }

    @Test fun opensOnABareHash() {
        assertEquals("", TagCompletion.queryAt(flow("see #"), FlowPos(0, 5))!!.text)
    }

    @Test fun staysShutInTheMiddleOfAWordAfterSpacesAndInHeadings() {
        assertNull(TagCompletion.queryAt(flow("C#"), FlowPos(0, 2)))
        assertNull(TagCompletion.queryAt(flow("# Title"), FlowPos(0, 7)))
        assertNull(TagCompletion.queryAt(flow("a #tag and"), FlowPos(0, 10)))
        val heading = flow("#tag").also { it.paragraphs[0].headingLevel = 1 }
        assertNull(TagCompletion.queryAt(heading, FlowPos(0, 4)))
    }

    @Test fun suggestsByPrefixMostUsedFirstWithoutTheExactTag() {
        val known = listOf("client-a" to 5, "client-b" to 9, "court" to 2, "client" to 1)
        assertEquals(listOf("client-b", "client-a"), TagCompletion.suggest(known, "Client"))
        assertEquals(listOf("client-b", "client-a", "court", "client"), TagCompletion.suggest(known, ""))
    }
}
