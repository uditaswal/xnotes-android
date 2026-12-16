package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class TypedNoteReachabilityTest {
    @Test fun homeNewNoteOpensTypedNotesInTheContinuousEditor() {
        assertTrue(Reachability.mentions("Backstage.kt", "NewNoteScreen("))
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "MarkdownNoteType(typed"))
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "MarkdownTemplates(markdownTemplate)"))
        assertTrue(Reachability.mentions("Editor.kt", "setup.markdownTemplate?.let"))
        assertTrue(Reachability.mentions("Editor.kt", "return readMarkdownDocument(uri, fileName)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "else if (editor.openIsMarkdown) {\n                com.xnotes.ui.TypedNotePane("))
        assertTrue(Reachability.mentions("Editor.kt", "flowLayout.layoutPageless(doc.flow"))
    }

    @Test fun typedPaneHostsThePanelOutsideThePagedEditor() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "editor.toggleSidebar()"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "SidePanel(editor, modifier ="))
    }

    @Test fun formatBarTemplatePickerAndDrawAreReachedFromThePane() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "TypedNoteFormatBar(editor, focused)"))
        assertTrue(Reachability.mentions("TypedNoteFormatBar.kt", "focused && !editor.readOnly && editor.flowEditingActive"))
        assertTrue(Reachability.mentions("TypedNoteFormatBar.kt", "editor.flowToggleList(ListKind.CHECK)"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "editor.applyTypedNoteTemplate(it)"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "editor.drawOnTypedNote(onOpenDrawNote)"))
        assertTrue(Reachability.mentions("CanvasView.kt", "if (st.pageless) {"))
    }

    /** The header folds away while typing, but the title and the note body stay. */
    @Test fun theCoverFoldsAwayOnlyWhileTheKeyboardIsUp() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "if (!keyboardUp) NoteCoverAndIcon(editor)"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "                    TypedNoteHeader(editor)\n"))
        Reachability.assertAllUsed("TypedNoteKeyboard.kt", "typedNoteKeyboardUp")
    }
}
