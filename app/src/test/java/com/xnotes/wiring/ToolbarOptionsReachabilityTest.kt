package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarOptionsReachabilityTest {
    @Test fun preferencesAndBothBarsUseTheNewControls() {
        assertTrue(Reachability.mentions("PreferencesPane.kt", "ToolbarColorPreferences(editor)"))
        assertTrue(Reachability.mentions("PreferencesPane.kt", "setVisible(entry.item, !entry.visible)"))
        assertTrue(Reachability.mentions("Toolbar.kt", "ActiveToolStatus(editor.tool)"))
        assertTrue(Reachability.mentions("InfiniteToolbar.kt", "ActiveToolStatus(editor.tool)"))
        assertTrue(Reachability.mentions("ToolbarOptions.kt", "editor.setToolbarColorPreference(index, it)"))
    }
}
