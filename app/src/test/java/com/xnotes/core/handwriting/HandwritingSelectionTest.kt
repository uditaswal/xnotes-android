package com.xnotes.core.handwriting

import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke
import com.xnotes.core.stroke.Sample
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandwritingSelectionTest {
    @Test fun rejectsAnotherSelectionPageOrMovedStroke() {
        val first = stroke(20.0)
        val other = stroke(20.0)
        val page = Page(600.0, 800.0, mutableListOf(first, other))
        val captured = HandwritingSelection(page, listOf(first))

        assertTrue(captured.matches(page, listOf(first)))
        assertFalse(captured.matches(page, listOf(other)))
        assertFalse(captured.matches(Page(600.0, 800.0, mutableListOf(first)), listOf(first)))

        first.translate(0.0, 25.0)
        assertFalse(captured.matches(page, listOf(first)))
    }

    @Test fun replacementAndUndoPreserveOtherItemsAndTheirOrder() {
        val behind = stroke(5.0)
        val first = stroke(20.0)
        val between = stroke(30.0)
        val last = stroke(40.0)
        val above = stroke(50.0)
        val original = listOf<CanvasItem>(behind, first, between, last, above)
        val page = Page(600.0, 800.0, original.toMutableList())
        val captured = HandwritingSelection(page, listOf(first, last))
        val result = stroke(60.0)
        val command = captured.replaceWith(result)

        command.redo()
        assertEquals(listOf(behind, result, between, above), page.items)
        command.undo()
        assertEquals(original, page.items)
    }

    private fun stroke(x: Double) =
        Stroke(Tool.PEN, ToolDefaults.configFor(Tool.PEN), listOf(Sample(x, 30.0, 1.0), Sample(x + 5.0, 42.0, 1.0)))
}
