package com.xnotes.core.search

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfSearchPlanTest {
    private val paragraphs = listOf(PdfSearchParagraph(0, "One one one"), PdfSearchParagraph(1, "Keep one"))

    @Test fun replacesRepeatedMatchesInOneParagraphFromTheEnd() {
        val plan = planPdfSearch(SearchQuery("one"), "", SearchText.of("One one one Keep one"), paragraphs)
        assertEquals(listOf(PdfSearchChange(0, "  ", 3), PdfSearchChange(1, "Keep ", 1)), plan.changes)
        assertEquals(0, plan.skipped)
    }

    @Test fun replacesOnlyTheSelectedMatchWithCaseAndWordOptions() {
        val query = SearchQuery("one", matchCase = true, wholeWords = true)
        val plan = planPdfSearch(query, "two", SearchText.of("One one one Keep one"), paragraphs, 4, 7)
        assertEquals(listOf(PdfSearchChange(0, "One two one", 1)), plan.changes)
        assertEquals(0, plan.skipped)
    }

    @Test fun refusesAmbiguousParagraphsAndPartialLigatures() {
        val repeated = listOf(PdfSearchParagraph(0, "same"), PdfSearchParagraph(1, "same"))
        val ambiguous = planPdfSearch(SearchQuery("same"), "x", SearchText.of("same other"), repeated)
        assertEquals(emptyList<PdfSearchChange>(), ambiguous.changes)
        assertEquals(1, ambiguous.skipped)
        val ligature = planPdfSearch(SearchQuery("f"), "", SearchText.of("ﬁ"), listOf(PdfSearchParagraph(0, "ﬁ")))
        assertEquals(1, ligature.skipped)
        assertEquals(emptyList<PdfSearchChange>(), ligature.changes)
    }

    @Test fun keepsGroupedAndOrdinaryParagraphsWithTheSameEngineIndexSeparate() {
        val blocks = listOf(PdfSearchParagraph(0, "one first"), PdfSearchParagraph(0, "one second"))
        val plan = planPdfSearch(SearchQuery("one"), "two", SearchText.of("one first one second"), blocks)
        assertEquals(listOf(PdfSearchChange(0, "two first", 1), PdfSearchChange(1, "two second", 1)), plan.changes)
        assertEquals(0, plan.skipped)
    }

    @Test fun refusesMatchesAcrossParagraphs() {
        val plan = planPdfSearch(SearchQuery("one Keep"), "", SearchText.of("One one one Keep one"), paragraphs)
        assertEquals(1, plan.skipped)
        assertEquals(emptyList<PdfSearchChange>(), plan.changes)
    }
}
