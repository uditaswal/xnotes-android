package com.xnotes.core.tasks

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskEditTest {
    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun editsOnlyTheDueValueAndKeepsOriginalSpacingAndLineEndings() {
        val original = "Heading\r\n\t*  [x]\t Draft  [[Case]] 📅\t2026-12-01  ⏫ \r\nNext"
        val expected = original.replace("2026-12-01", "2026-12-14")
        assertEquals(expected, TaskEdit.setDueDate(original, 1, today))
        assertEquals(expected.replace(" 📅\t2026-12-14", ""), TaskEdit.setDueDate(expected, 1, null))
        assertEquals(original, TaskEdit.toggleDone(original, 0, today))
    }

    @Test
    fun completingAndReopeningPreservesOtherBytes() {
        val original = "- [ ] File    🔽  \r"
        val done = "- [x] File    🔽 ✅ 2026-12-14  \r"
        assertEquals(done, TaskEdit.toggleDone(original, 0, today))
        assertEquals(original, TaskEdit.toggleDone(done, 0, today))
        assertEquals("- [x] ✅ 2026-12-14", TaskEdit.toggleDone("- [ ]", 0, today))
    }

    @Test
    fun appendsWeeklyOccurrenceAfterCurrentSubtreeWithDatesShifted() {
        val original = "- [ ] Review 🔁 every week 🛫 2026-12-12 📅 2026-12-14 🆔 old\r\n  - [x] Read\r\nEND"
        val result = TaskEdit.toggleDone(original, 0, today)
        assertEquals(
            "- [x] Review 🔁 every week 🛫 2026-12-12 📅 2026-12-14 🆔 old ✅ 2026-12-14\r\n" +
                "  - [x] Read\r\n- [ ] Review 🔁 every week 🛫 2026-12-19 📅 2026-12-21\r\nEND",
            result,
        )
        assertNull(TaskParser.parse(result).last().done)
    }

    @Test
    fun recurrenceCanUseCompletionDayAndWorksAtEndOfFile() {
        assertEquals(
            "- [x] File 🔁 every 2 weeks when done 📅 2026-12-01 ✅ 2026-12-14\n" +
                "- [ ] File 🔁 every 2 weeks when done 📅 2026-12-28",
            TaskEdit.toggleDone("- [ ] File 🔁 every 2 weeks when done 📅 2026-12-01", 0, today),
        )
    }

    @Test
    fun keepsTheObsidianBlockReferenceAtTheEndOfTheOriginalTask() {
        val original = "- [ ] File 🔁 every week ^filing"
        val dated = TaskEdit.setDueDate(original, 0, today)
        assertEquals("- [ ] File 🔁 every week 📅 2026-12-14 ^filing", dated)
        assertEquals(
            "- [x] File 🔁 every week 📅 2026-12-14 ✅ 2026-12-14 ^filing\n" +
                "- [ ] File 🔁 every week 📅 2026-12-21",
            TaskEdit.toggleDone(dated, 0, today),
        )
    }

    @Test
    fun childUsesSiblingIndentationAndDoesNotSplitAFencedBlock() {
        val original = "- [ ] Case\n\t- [ ] Draft\n\t```\n\t- [ ] example\n\t```\n- [ ] Next"
        assertEquals(original.replace("\n- [ ] Next", "\n\t- [ ] File\n- [ ] Next"), TaskEdit.addSubtask(original, 0, "File"))
        assertEquals("- [ ] Case\n  - [ ] File", TaskEdit.addSubtask("- [ ] Case", 0, "File"))
    }
}
