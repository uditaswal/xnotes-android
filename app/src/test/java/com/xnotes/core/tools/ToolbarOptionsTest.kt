package com.xnotes.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarOptionsTest {
    @Test fun toolVisibilityChangesKeepOrderAndRoundTrip() {
        val before = ToolbarLayout.DEFAULT
        val hidden = before.setVisible(ToolbarItem.PEN, false)
        assertFalse(hidden.isVisible(ToolbarItem.PEN))
        assertTrue(before.isVisible(ToolbarItem.PEN))
        assertFalse(hidden.toolEntries.first { it.item == ToolbarItem.PEN }.visible)
        assertEquals(before.toolEntries.map { it.item }, hidden.toolEntries.map { it.item })
        val raw = hidden.sections.map { section -> section.entries.map { it.item.id to it.visible } }
        val restored = ToolbarLayout.fromRaw(raw)
        assertEquals(hidden, restored)
        assertEquals(before, restored.setVisible(ToolbarItem.PEN, true))
    }

    @Test fun toolListMatchesEachBarsAvailableButtons() {
        for (layout in listOf(ToolbarLayout.DEFAULT, ToolbarLayout.CANVAS_DEFAULT)) {
            assertTrue(layout.toolEntries.any { it.item == ToolbarItem.PEN })
            assertFalse(layout.toolEntries.any { it.item == ToolbarItem.COLORS || it.item == ToolbarItem.IMAGE })
        }
        assertFalse(ToolbarLayout.CANVAS_DEFAULT.toolEntries.any { it.item == ToolbarItem.TEXT })
        assertTrue(ToolbarLayout.DEFAULT.toolEntries.any { it.item == ToolbarItem.RULER })
        assertTrue(ToolbarLayout.DEFAULT.toolEntries.any { it.item == ToolbarItem.WAND })
        assertTrue(ToolbarLayout.CANVAS_DEFAULT.toolEntries.any { it.item == ToolbarItem.WAND })
        assertFalse(ToolbarLayout.CANVAS_DEFAULT.toolEntries.any { it.item == ToolbarItem.RULER })
    }
}
