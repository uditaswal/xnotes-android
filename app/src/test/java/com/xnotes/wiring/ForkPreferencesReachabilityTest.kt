package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class ForkPreferencesReachabilityTest {
    @Test fun forkControlsAreComposedFromThePreferencesPage() {
        assertTrue(Reachability.mentions("PreferencesPane.kt", "prefGroups(s, c)"))
        assertTrue(Reachability.mentions("PreferencePages.kt", "forkPreferenceGroups(s, c)"))
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "NavPanelPreference(p, s::updateHome)"))
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "VaultSecuritySection(s.editor)"))
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "DailyPreferences()"))
    }
}
