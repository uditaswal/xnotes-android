package com.xnotes.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ExplorerTreeTest {
    private val children = mapOf(
        "root" to listOf("briefs", "evidence", "index"),
        "briefs" to listOf("drafts", "motion"),
        "drafts" to listOf("outline"),
        "evidence" to listOf("exhibit"),
    )

    @Test
    fun `flattens only visible branches in depth first order`() {
        val rows = flattenExplorerTree("root", setOf("briefs", "drafts"), children, { it }, children::containsKey)
        assertEquals(listOf("briefs", "drafts", "outline", "motion", "evidence", "index"), rows.map { it.id })
        assertEquals(listOf("root", "briefs", "drafts"), rows[2].ancestors)
    }

    @Test
    fun `retains an unloaded folder and ignores repeated provider ids`() {
        val rows = flattenExplorerTree("root", setOf("briefs", "missing"),
            mapOf("root" to listOf("briefs", "missing"), "briefs" to listOf("root", "missing")),
            { it }, { true })
        assertEquals(listOf("briefs", "missing"), rows.map { it.id })
    }
}
