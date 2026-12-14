package com.xnotes.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteSearchQueryTest {
    @Test
    fun wordsAreQuotedAndTheLastGetsAPrefixStar() {
        assertEquals("\"hearing\" \"notes\"*", NoteSearchQuery.toMatch("hearing notes"))
    }

    @Test
    fun syntaxCharactersAndOperatorsAreDefused() {
        assertEquals("\"smith\" \"OR\" \"jones\"*", NoteSearchQuery.toMatch("smith OR -jones:"))
    }

    @Test
    fun quotedPhrasesStayPhrases() {
        assertEquals("\"breach of contract\" \"fee\"*", NoteSearchQuery.toMatch("\"breach of contract\" fee"))
    }

    @Test
    fun nothingSearchableGivesNull() {
        assertNull(NoteSearchQuery.toMatch("  \" - : \" "))
    }
}
