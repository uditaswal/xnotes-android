package com.xnotes.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerDropTest {
    private val folder = ExplorerMoveSource("root/Briefs", "root", folder = true)
    private val note = ExplorerMoveSource("root/Note.xnote", "root", folder = false)

    @Test
    fun `rejects the folder itself and descendants anywhere in the selection`() {
        assertFalse(canDropExplorerEntries(listOf(note, folder), folder.id))
        assertFalse(canDropExplorerEntries(listOf(note, folder), "${folder.id}/Drafts"))
        assertFalse(canDropExplorerEntries(listOf(folder), "opaque-id", setOf(folder.id)))
        assertTrue(canDropExplorerEntries(listOf(note, folder), "${folder.id} old"))
    }

    @Test
    fun `requires at least one entry to change parent`() {
        assertFalse(canDropExplorerEntries(emptyList(), "root"))
        assertFalse(canDropExplorerEntries(listOf(folder, note), "root"))
        assertTrue(canDropExplorerEntries(listOf(folder, note.copy(parent = "elsewhere")), "root"))
    }
}
