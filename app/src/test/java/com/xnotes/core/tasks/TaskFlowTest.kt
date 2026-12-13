package com.xnotes.core.tasks

import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TextFlow
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskFlowTest {
    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun recurrenceAndCompletionShareOneUndoAndPreserveStyledText() {
        val lead = CharStyle(bold = true)
        val original = "Review 🔁 every week 📅 2026-12-14"
        val task = Paragraph(mutableListOf(Run("Review", lead), Run(original.drop(6))), list = ListKind.CHECK)
        val child = Paragraph(indent = 1, list = ListKind.CHECK)
        val flow = TextFlow().apply { paragraphs.addAll(listOf(task, child)) }
        val command = requireNotNull(TaskFlow.toggle(flow, 0, today))
        assertTrue(task.checked)
        assertEquals(original + " ✅ 2026-12-14", task.plainText())
        assertEquals(3, flow.paragraphs.size)
        assertEquals("Review 🔁 every week 📅 2026-12-21", flow.paragraphs.last().plainText())
        assertEquals(lead, flow.paragraphs.last().runs.first().style)
        command.undo()
        assertFalse(task.checked)
        assertEquals(original, task.plainText())
        assertEquals(listOf(task, child), flow.paragraphs)
        command.redo()
        assertTrue(task.checked)
        assertEquals(3, flow.paragraphs.size)
    }

    @Test
    fun setsDateAndIdTogetherAndAddsANestedTask() {
        val flow = TextFlow().apply { paragraphs.add(Paragraph(list = ListKind.CHECK)) }
        val edit = requireNotNull(TaskFlow.setDetails(flow, 0, today, "example"))
        assertEquals("- [ ] 📅 2026-12-14 🆔 example", TaskFlow.markdown(flow))
        val (insert, caret) = requireNotNull(TaskFlow.addChild(flow, 0))
        assertEquals(FlowPos(1, 0), caret)
        assertEquals(TaskProgress(0, 1), TaskEntry.from(TaskFlow.markdown(flow)).first().progress)
        insert.undo()
        edit.undo()
        assertEquals("- [ ] ", TaskFlow.markdown(flow))
    }
}
