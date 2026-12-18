package com.xnotes.core.tools

import com.xnotes.settings.EditorSidebarTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSidebarTabsTest {
    @Test fun unknownSettingsFallBackAndTypedNotesKeepATab() {
        assertEquals(EditorSidebarTabs.DEFAULT, EditorSidebarTabs.parse(listOf("unknown")))
        val tabs = setOf("pages", "annotations", "bookmarks")
        assertEquals(tabs, EditorSidebarTabs.toggle(tabs, "bookmarks"))
        assertTrue("comments" in EditorSidebarTabs.toggle(tabs, "comments"))
        assertEquals(setOf("bookmarks"), EditorSidebarTabs.parse(listOf("bookmarks", "unknown", "bookmarks")))
    }
}
