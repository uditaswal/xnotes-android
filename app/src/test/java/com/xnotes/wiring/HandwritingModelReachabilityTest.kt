package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class HandwritingModelReachabilityTest {
    @Test fun inputPreferencesExposeTheModelDownload() {
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "HandwritingModelPreference()"))
        assertTrue(Reachability.mentions("HandwritingModelPreference.kt", "engine.prepare()"))
        assertTrue(Reachability.mentions("HandwritingModelPreference.kt", "engine.downloadWifiAvailable().collect"))
        assertTrue(Reachability.mentions("HandwritingModelPreference.kt", "false -> R.string.hw_model_waiting_wifi"))
        assertTrue(Reachability.mentions("Editor.kt", "engine.recognizeLine(line)"))
    }
}
