package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictNamesTest {
    @Test
    fun syncthingCopyPointsAtItsOriginal() {
        assertEquals("Case.md", ConflictNames.originalName("Case.sync-conflict-20240101-120000-ABCDEFG.md"))
    }

    @Test
    fun dropboxStyleCopiesAreRecognised() {
        assertEquals("Case.md", ConflictNames.originalName("Case (conflicted copy).md"))
        assertEquals("Case.md", ConflictNames.originalName("Case (John's conflicted copy 2024-01-01).md"))
    }

    @Test
    fun ordinaryNotesAreNotConflicts() {
        assertFalse(ConflictNames.isConflict("Notes (1).md"))
        assertNull(ConflictNames.originalName("Hearing notes.md"))
    }

    @Test
    fun pairsAreFoundOnlyWhenTheOriginalExists() {
        val names = listOf("Case.md", "Case (conflicted copy).md", "Other (conflicted copy).md")
        assertEquals(setOf("Case.md"), ConflictNames.withConflicts(names))
        assertTrue(ConflictNames.isConflict("Other (conflicted copy).md"))
    }
}
