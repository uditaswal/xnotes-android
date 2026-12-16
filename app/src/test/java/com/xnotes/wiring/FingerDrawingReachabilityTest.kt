package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class FingerDrawingReachabilityTest {
    @Test fun bothPenToolbarsOpenTheSharedFingerDrawingSwitch() {
        assertTrue(Reachability.mentions("Toolbar.kt", "ToolConfigPopup(editor, tool, preferencesEditor = editor)"))
        assertTrue(Reachability.mentions("InfiniteToolbar.kt", "ToolConfigPopup(editor, tool, preferencesEditor)"))
        assertTrue(Reachability.mentions("Popups.kt", "FingerDrawingMenu(preferencesEditor)"))
    }
}
