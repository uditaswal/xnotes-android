package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class NoteReplaceReachabilityTest {
    @Test fun findPanelReachesNoteReplacement() {
        assertTrue(Reachability.mentions("SearchTab.kt", "NoteReplaceControls(editor, results)"))
        assertTrue(Reachability.mentions("NoteReplaceControls.kt", "editor.replaceNoteSearchMatches("))
        assertTrue(Reachability.mentions("Editor.kt", "NoteReplace.apply("))
    }
}
