package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class DailyHoursReachabilityTest {
    @Test fun preferencesAndDailyNotesExposeHours() {
        assertTrue(Reachability.mentions("DailyPreferences.kt", "DailyHoursPreferences(settings)"))
        assertTrue(Reachability.mentions("DailyNotes.kt", "if (editor.openIsMarkdown) DailyNoteHours(editor)"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "DailyNoteHours(editor)"))
        Reachability.assertAllUsed("DailyHoursControls.kt", "DailyHoursPreferences", "DailyNoteHours")
        assertTrue(Reachability.mentions("DailyStore.kt", "settings.hoursPlan().forDate(date)"))
    }

    @Test fun bothNoteFormatsUseTheChosenHoursAtCreation() {
        assertTrue(Reachability.mentions("Editor.kt", "dailyTimetableStyle(appContext, rawName, setup.style)"))
        assertTrue(Reachability.mentions("Editor.kt", "dailyMarkdownHours(appContext, rawName, initial)"))
        assertTrue(Reachability.mentions("TypedNoteActions.kt", "dailyMarkdownHours(appContext, name, initial)"))
        assertTrue(Reachability.mentions("Toolbar.kt", "if (editor.canUseHandwrittenTools) DailyHandwrittenHours(editor)"))
        assertTrue(Reachability.mentions("DailyHandwrittenHours.kt", "editor.setDocumentStyle(DailyTemplateHours.apply(doc.style, next), overrides)"))
    }
}
