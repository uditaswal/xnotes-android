package com.xnotes.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteSearchQueryTest {
    @Test fun trailingWordUsesFts4PrefixSyntax() {
        assertEquals("\"hearing\" \"not*\"", NoteSearchQuery.toMatch("hearing not"))
    }

    @Test fun syntaxCharactersAndOperatorsAreDefused() {
        assertEquals("\"smith\" \"or\" \"jones*\"", NoteSearchQuery.toMatch("smith OR -jones:"))
    }

    @Test fun quotedPhrasesAndQuotedSingleWordsStayExact() {
        assertEquals("\"breach of contract\" \"fee*\"", NoteSearchQuery.toMatch("\"breach of contract\" fee"))
        assertEquals("\"notes\"", NoteSearchQuery.toMatch("\"notes\""))
    }

    @Test fun mixedCaseAndDecomposedAccentsUseTheSameFtsTokens() {
        assertEquals(NoteSearchQuery.toMatch("café"), NoteSearchQuery.toMatch("CAFE\u0301"))
        // unicode61 matches the accent-free prefix against the accented spelling in the page.
        val text = SearchText.of("Café notes")
        assertEquals(listOf(0, 3), text.find(SearchQuery("CAF")).toList())
        assertEquals(listOf(0, 4), text.find(SearchQuery("CAFE")).toList())
    }

    @Test fun nothingSearchableGivesNull() {
        assertNull(NoteSearchQuery.toMatch("  \" - : \" "))
    }
}
