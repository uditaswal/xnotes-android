package com.xnotes.wiring

import com.xnotes.core.tray.TrayItem
import com.xnotes.core.tray.TrayStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A phone upgraded from a build that saved its tray before the Files entry existed must still reach
 * the Files drawer, and the tray's + must stay on screen so an emptied tray can be filled again.
 */
class TrayFilesMigrationTest {
    @Test fun anOldEmptyTrayGainsFiles() =
        assertEquals(listOf(TrayItem.FILES), TrayItem.migrate(emptyList(), filesOffered = false))

    @Test fun anOldTrayGainsFilesAndKeepsItsOrder() =
        assertEquals(
            listOf(TrayItem.FILES, TrayItem.CLOCK, TrayItem.TIMER),
            TrayItem.migrate(listOf(TrayItem.CLOCK, TrayItem.TIMER), filesOffered = false),
        )

    @Test fun filesIsNotAddedTwice() =
        assertEquals(
            listOf(TrayItem.CLOCK, TrayItem.FILES),
            TrayItem.migrate(listOf(TrayItem.CLOCK, TrayItem.FILES), filesOffered = false),
        )

    @Test fun aUserWhoRemovedFilesAfterTheMigrationKeepsItRemoved() =
        assertEquals(listOf(TrayItem.CLOCK), TrayItem.migrate(listOf(TrayItem.CLOCK), filesOffered = true))

    @Test fun theStripAndItsPlusShowWithOneTabAndAnEmptyTray() {
        assertTrue(TrayStrip.shown(home = false, hidden = false, openTabs = 1))
        assertEquals(false, TrayStrip.shown(home = true, hidden = false, openTabs = 1))
        assertEquals(false, TrayStrip.shown(home = false, hidden = true, openTabs = 1))
        assertEquals(false, TrayStrip.shown(home = false, hidden = false, openTabs = 0))
    }

    @Test fun theTrayRestoresThroughTheMigrationAndRecordsIt() {
        assertTrue(Reachability.mentions("TrayState.kt", "TrayItem.migrate(stored, filesOffered = o.optBoolean(FILES_OFFERED, false))"))
        assertTrue(Reachability.mentions("TrayState.kt", ".put(FILES_OFFERED, true)"))
        assertTrue(Reachability.mentions("TabBar.kt", "TrayStrip.shown(home = tabs.home, hidden = tabs.hidden, openTabs = tabs.strip.order.size)"))
    }

    @Test fun theFilesCellExplainsAMissingFolder() =
        assertTrue(Reachability.mentions("TrayBar.kt", "R.string.ux_files_no_folder"))
}
