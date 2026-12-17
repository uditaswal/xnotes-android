package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** More must remain available even when every top-bar action is unpinned. */
class ToolbarNavigationReachabilityTest {
    @Test fun theStripHostsMoreAndItsVisibilitySettings() {
        assertTrue(Reachability.mentions("TabBar.kt", "TrayCells(editor)"))
        assertTrue(Reachability.mentions("TrayBar.kt", "MoreCell("))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.unpinned(tray.items)"))
        assertTrue(Reachability.mentions("TrayBar.kt", "R.string.tray_customize"))
        assertTrue(Reachability.mentions("TrayBar.kt", "tray.toggle(item)"))
    }

    @Test fun unpinnedActionsUseTheExistingControls() {
        for (control in listOf("TimerPopover(tray, onCloseAction)", "PomodoroPopover(tray)",
            "StopwatchPopover(tray)", "ClockOptions(tray)")) {
            assertTrue(Reachability.mentions("TrayBar.kt", control))
        }
        assertTrue(Reachability.mentions("TrayBar.kt", "onClick = { onAction(item) }"))
        assertTrue(Reachability.mentions("TrayBar.kt", "activate(it, acknowledgeFinished = false)"))
        assertTrue(Reachability.mentions("TrayBar.kt", "Text(overflowTrayLabel(tray, item))"))
    }

    @Test fun restoredToolbarSettingsRunTheDefaultMigration() {
        assertTrue(Reachability.mentions("com/xnotes/settings/Settings.kt", "ToolbarLayout.migratePreviousDefault(layout, fallback)"))
    }

    @Test fun allToolbarSurfacesUseTheMarkerIcon() {
        for (file in listOf("Toolbar.kt", "InfiniteToolbar.kt", "ToolbarCustomizer.kt")) {
            assertTrue(Reachability.mentions(file, "R.drawable.ic_stroke_highlighter"))
        }
    }
}
