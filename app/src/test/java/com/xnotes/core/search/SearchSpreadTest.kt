package com.xnotes.core.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSpreadTest {
    @Test fun aNoteWithManyPassagesLeavesRoomForTheOthers() {
        val hits = List(100) { "Acme" to it } + listOf("Zeta" to 0)
        val shown = SearchSpread.spread(hits.iterator(), { it.first }, perNote = 3, limit = 10)
        assertEquals(listOf("Acme" to 0, "Acme" to 1, "Acme" to 2, "Zeta" to 0), shown)
    }

    @Test fun theListStopsAtTheLimit() {
        val hits = List(50) { "n$it" }
        assertEquals(20, SearchSpread.spread(hits.iterator(), { it }, perNote = 3, limit = 20).size)
    }
}
