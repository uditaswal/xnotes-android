package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class CustomTemplateReachabilityTest {
    @Test fun pickerOpensTheEditorAndSavesThroughTheLibrary() {
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "editTemplate(null)"))
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "onEdit = { editTemplate(e) }"))
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "CustomTemplateEditor("))
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "onSave = editor::saveCustomTemplate"))
        assertTrue(Reachability.mentions("Editor.kt", "TemplateLibrary.saveEdited(text, source)"))
    }
}
