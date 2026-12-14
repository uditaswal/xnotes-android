package com.xnotes.core.tags

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagTreeTest {
    private val pairs = listOf(
        "client-a" to "n1", "client-a" to "n2", "court/high" to "n1", "court/low" to "n3", "court" to "n4",
    )

    @Test fun countsNotesNotOccurrencesAndRollsUpChildren() {
        val roots = TagTree.build(pairs)
        val court = roots.single { it.segment == "court" }
        assertEquals(setOf("n4"), court.notes)
        assertEquals(setOf("n1", "n3", "n4"), court.all)
        assertEquals(3, court.count)
        assertEquals(2, roots.single { it.segment == "client-a" }.count)
    }

    @Test fun mostUsedComesFirst() {
        assertEquals(listOf("court", "client-a"), TagTree.build(pairs).map { it.segment })
    }

    @Test fun rowsShowChildrenOnlyWhenExpanded() {
        val roots = TagTree.build(pairs)
        assertEquals(2, TagTree.rows(roots, emptySet()).size)
        val open = TagTree.rows(roots, setOf("court"))
        assertEquals(listOf("court", "high", "low", "client-a").sorted(), open.map { it.node.segment }.sorted())
        assertEquals(1, open.first { it.node.segment == "high" }.depth)
        assertTrue(open.first { it.node.segment == "court" }.expanded)
    }

    @Test fun isWithinMatchesWholeSegmentsOnly() {
        assertTrue(TagTree.isWithin("a/b", "a"))
        assertTrue(TagTree.isWithin("a", "a"))
        assertTrue(!TagTree.isWithin("ab", "a"))
    }

    @Test fun snippetCentresOnTheTag() {
        val text = "x".repeat(200) + " call #client-a now " + "y".repeat(200)
        val snippet = TagSnippet.around(text, "client-a")!!
        assertTrue(snippet.contains("#client-a"))
        assertTrue(snippet.length < 120)
        assertNull(TagSnippet.around("nothing here", "client-a"))
        assertNotNull(TagSnippet.around("#client-a/sub", "client-a"))
    }
}
