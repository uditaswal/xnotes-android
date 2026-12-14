package com.xnotes

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the activity's layer order. A dialog that opens from Home must not sit in the layer that
 * is only composed while a note is open, or it never appears.
 */
class EditorActivityLayoutTest {
    private fun source(): String {
        val rel = "src/main/java/com/xnotes/EditorActivity.kt"
        val file = listOf(File(rel), File("app/$rel")).first { it.exists() }
        return file.readText()
    }

    @Test
    fun sheetScreenIsComposedOutsideTheNoteOpenLayer() {
        val text = source()
        val sheet = text.indexOf("com.xnotes.ui.SheetScreen(")
        val top = text.indexOf("// TOP LAYER")
        assertTrue("SheetScreen must come before the note-open layer", sheet in 0 until top)
    }
}
