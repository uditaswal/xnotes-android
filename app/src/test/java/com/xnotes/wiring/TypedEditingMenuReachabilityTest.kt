package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class TypedEditingMenuReachabilityTest {
    @Test fun moreEditingToolsAreOnTheTypedNoteFormatBar() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "TypedNoteFormatBar(editor, focused)"))
        assertTrue(Reachability.mentions("TypedNoteFormatBar.kt", "TypedNoteEditingMenu(editor, paragraph, style)"))
        assertTrue(Reachability.mentions("TypedNoteEditingMenu.kt", "editor.flowToggleUnderline()"))
    }
}
