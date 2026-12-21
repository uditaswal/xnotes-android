package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarOptionsReachabilityTest {
    @Test fun preferencesAndBothBarsUseTheNewControls() {
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "ToolbarColorPreferences(s.editor)"))
        assertTrue(Reachability.mentions("ToolbarCustomizer.kt", "apply(current().toggleVisible(sec, i))"))
        assertTrue(Reachability.mentions("Toolbar.kt", "ActiveToolStatus(editor.tool)"))
        assertTrue(Reachability.mentions("InfiniteToolbar.kt", "ActiveToolStatus(editor.tool)"))
        assertTrue(Reachability.mentions("ToolbarOptions.kt", "editor.setToolbarColorPreference(index, it)"))
    }
}
