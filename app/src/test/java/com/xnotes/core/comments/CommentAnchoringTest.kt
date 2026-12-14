package com.xnotes.core.comments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CommentAnchoringTest {
    private val text = "The tenant shall pay rent monthly. The landlord shall repair the roof. The tenant shall pay deposit."

    private fun anchorOn(quote: String, nth: Int = 0): TextAnchor {
        var at = -1
        repeat(nth + 1) { at = text.indexOf(quote, at + 1) }
        return CommentAnchoring.anchorFor(text, at, at + quote.length)
    }

    @Test fun anchoringSurvivesInsertingTextBeforeTheQuote() {
        val anchor = anchorOn("repair the roof")
        val edited = "PREFACE added later. " + text
        val at = CommentAnchoring.locate(edited, anchor)!!
        assertEquals("repair the roof", edited.substring(at, at + anchor.quote.length))
    }

    @Test fun repeatedQuoteIsToldApartByItsContext() {
        val anchor = anchorOn("The tenant shall pay", 1)
        val edited = "Intro. " + text
        val at = CommentAnchoring.locate(edited, anchor)!!
        assertEquals(edited.lastIndexOf("The tenant shall pay"), at)
    }

    @Test fun lostQuoteIsReportedNotGuessed() {
        val anchor = anchorOn("repair the roof")
        assertNull(CommentAnchoring.locate(text.replace("repair the roof", "fix it"), anchor))
        assertNull(CommentAnchoring.reanchor("nothing here", anchor))
    }

    @Test fun reanchorRefreshesOffsetAndContext() {
        val anchor = anchorOn("repair the roof")
        val edited = "XX " + text
        val fresh = CommentAnchoring.reanchor(edited, anchor)
        assertNotNull(fresh)
        assertEquals(anchor.offset + 3, fresh!!.offset)
        assertEquals("repair the roof", fresh.quote)
    }
}
