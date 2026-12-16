package com.xnotes.ui

import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.Command
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import org.junit.Assert.assertEquals
import org.junit.Test

class StickyEditorTest {
    @Test fun titleAndBodyHaveSeparateUndoBursts() {
        val note = StickyItem(Pt(0.0, 0.0), content = StickyContent("Original body"))
        val editor = StickyEditorState()
        val edits = mutableListOf<Command>()
        val apply: (Command?) -> Unit = { command ->
            if (command != null) {
                command.redo()
                edits.add(command)
            }
        }
        editor.show(note)
        editor.rename(note, "R", apply)
        editor.rename(note, "Review", apply)
        editor.type(note, "Updated body", apply)
        assertEquals(2, edits.size)
        assertEquals("Review", note.preview)
        edits[1].undo()
        assertEquals("Original body", note.content.text)
        assertEquals("Review", note.content.title)
        edits[0].undo()
        assertEquals("", note.content.title)
        assertEquals("Original body", note.preview)
        edits[0].redo()
        edits[1].redo()
        assertEquals("Review", note.preview)
        assertEquals("Updated body", note.content.text)
    }

    @Test fun lockedAndOversizedTitlesAreIgnored() {
        val note = StickyItem(Pt(0.0, 0.0))
        val editor = StickyEditorState()
        editor.show(note)
        var changes = 0
        val apply: (Command?) -> Unit = { changes++ }
        editor.rename(note, "x".repeat(StickyItem.MAX_TITLE + 1), apply)
        note.locked = true
        editor.rename(note, "Locked", apply)
        assertEquals(0, changes)
        assertEquals("", note.content.title)
    }
}
