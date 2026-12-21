package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSyncReachabilityTest {
    @Test fun preferencesAndExplorerOpenTheSyncPage() {
        assertTrue(Reachability.mentions("PreferencesPane.kt", "prefGroups(s, c)"))
        assertTrue(Reachability.mentions("PreferencePages.kt", "PrefCategory.SYNC -> syncGroups(s)"))
        assertTrue(Reachability.mentions("PreferencePages.kt", "s.onOpenSync()"))
        assertTrue(Reachability.mentions("Backstage.kt", "BackstageView.SYNC -> SyncPane(editor"))
        assertTrue(Reachability.mentions("SyncPane.kt", "SyncEngine.connect"))
    }
}
