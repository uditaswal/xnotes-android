package com.xnotes.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickSwitcherRankerTest {
    private fun note(title: String, id: String = title, kind: QuickItem.Kind = QuickItem.Kind.NOTE) =
        QuickItem(id, title, kind)

    @Test fun anEmptyQueryKeepsTheGivenOrder() {
        val items = listOf(note("b"), note("a"), note("c"))
        assertEquals(items, QuickSwitcherRanker.rank("  ", items))
    }

    @Test fun everyWordTypedMustMatch() {
        val items = listOf(note("Project plan 2024"), note("Plan of attack"), note("Holiday"))
        assertEquals(listOf("Project plan 2024"), QuickSwitcherRanker.rank("proj plan", items).map { it.title })
    }

    @Test fun caseAndAccentsAreIgnored() {
        assertTrue(QuickSwitcherRanker.score("cafe", "Café notes") > 0)
        assertTrue(QuickSwitcherRanker.score("NOTES", "café notes") > 0)
    }

    @Test fun prefixBeatsWordStartBeatsContainsBeatsScattered() {
        val prefix = QuickSwitcherRanker.score("tax", "Tax return")
        val word = QuickSwitcherRanker.score("tax", "Annual tax return")
        val inside = QuickSwitcherRanker.score("tax", "Syntax notes")
        val scattered = QuickSwitcherRanker.score("tax", "Total of axes")
        assertTrue(prefix > word)
        assertTrue(word > inside)
        assertTrue(inside > scattered)
        assertTrue(scattered > 0)
    }

    @Test fun lettersOutOfOrderDoNotMatch() {
        assertTrue(QuickSwitcherRanker.score("xat", "Tax") < 0)
    }

    @Test fun aNoteBothRecentAndFoundAppearsOnceAsTheRecent() {
        val items = listOf(
            note("Case file", id = "u1"),
            note("Case file", id = "u1", kind = QuickItem.Kind.RECENT),
        )
        val ranked = QuickSwitcherRanker.rank("case", items)
        assertEquals(1, ranked.size)
        assertEquals(QuickItem.Kind.RECENT, ranked[0].kind)
    }

    @Test fun aRecentOutranksAnEqualMatchByName() {
        val items = listOf(note("Notes A", id = "a"), note("Notes B", id = "b", kind = QuickItem.Kind.RECENT))
        assertEquals("b", QuickSwitcherRanker.rank("notes", items).first().id)
    }

    @Test fun theLimitIsApplied() {
        val items = (1..50).map { note("Note $it") }
        assertEquals(5, QuickSwitcherRanker.rank("note", items, limit = 5).size)
        assertEquals(5, QuickSwitcherRanker.rank("", items, limit = 5).size)
    }
}
