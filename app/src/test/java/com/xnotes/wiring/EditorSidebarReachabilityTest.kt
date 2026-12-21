package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSidebarReachabilityTest {
    @Test fun preferencesControlThePanel() {
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "EditorSidebarPreferences(p.editorSidebarTabs)"))
        assertTrue(Reachability.mentions("SidePanel.kt", "in editor.preferences.editorSidebarTabs"))
        assertTrue(Reachability.mentions("Preferences.kt", "editor_sidebar_tabs"))
        assertTrue(Reachability.mentions("SidePanel.kt", "current in availableTabs(editor)"))
        assertTrue(Reachability.mentions("Toolbar.kt", "editor.sidePanelTab = SidePanelTab.BOOKMARKS"))
    }
}
