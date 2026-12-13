package com.xnotes.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueryTest {
    @Test
    fun wordsAreQuotedAndTheLastGetsAPrefixStar() {
        assertEquals("\"hearing\" \"notes\"*", SearchQuery.toMatch("hearing notes"))
    }

    @Test
    fun syntaxCharactersAndOperatorsAreDefused() {
        assertEquals("\"smith\" \"OR\" \"jones\"*", SearchQuery.toMatch("smith OR -jones:"))
    }

    @Test
    fun quotedPhrasesStayPhrases() {
        assertEquals("\"breach of contract\" \"fee\"*", SearchQuery.toMatch("\"breach of contract\" fee"))
    }

    @Test
    fun nothingSearchableGivesNull() {
        assertNull(SearchQuery.toMatch("  \" - : \" "))
    }
}
