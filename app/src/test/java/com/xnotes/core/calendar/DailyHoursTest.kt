package com.xnotes.core.calendar

import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.template.TemplateEval
import com.xnotes.core.template.TemplatePage
import com.xnotes.core.template.TemplateValues
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.PageStyle
import com.xnotes.format.TemplateReader
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyHoursTest {
    @Test fun dateOverridesWeekdayAndDefaultWithoutMutatingThem() {
        val monday = LocalDate.of(2026, 12, 14)
        val night = DailyHours(22, 6)
        val plan = DailyHoursPlan(DailyHours(), mapOf(DayOfWeek.MONDAY to night), mapOf(monday to DailyHours(8, 20)))
        assertEquals(DailyHours(8, 20), plan.forDate(monday))
        assertEquals(night, plan.forDate(monday.plusWeeks(1)))
        assertEquals(DailyHours(), plan.forDate(monday.plusDays(1)))
        assertEquals(night, plan.copy(default = DailyHours(7, 21)).forDate(monday.plusWeeks(1)))
    }

    @Test fun overnightHoursWrapAndInvalidBoundsAreRejected() {
        assertEquals(listOf(22, 23, 0, 1, 2), DailyHours(22, 2).hours())
        assertEquals((6..22).toList(), DailyHours().hours())
        assertNull(DailyHours.parse("6,6"))
        assertNull(DailyHours.parse("25,8"))
        assertEquals(DailyHours(22, 2), DailyHours.parse(DailyHours(22, 2).encode()))
    }

    @Test fun markdownChangesOnlyTheNewSchedule() {
        val template = File("src/main/assets/md_templates/daily-timetable.md").readText()
        val text = DailyHoursMarkdown.fill(template, DailyHours(22, 2))
        assertTrue(text.contains("Waking hours 22:00–02:00"))
        assertTrue(text.contains("| 23:00 | |\n| 00:00 | |"))
        assertTrue(text.contains("Top three priorities"))
        assertTrue(text.contains("## Check-in"))
        assertEquals("Other note", DailyHoursMarkdown.fill("Other note", DailyHours()))
    }

    @Test fun editingKeepsFilledRowsAndCanUndoAndRedo() {
        val template = File("src/main/assets/md_templates/daily-timetable.md").readText()
            .replace("| 06:00 | |", "| 06:00 | Breakfast |")
        val flow = MarkdownSource(template).flow()
        val before = flow.plainText()
        val command = DailyHoursFlow.change(flow, DailyHours(22, 2))
        assertNotNull(command)
        val after = flow.plainText()
        assertTrue(after.contains("Breakfast"))
        assertTrue(after.contains("Waking hours 22:00–02:00"))
        assertEquals(DailyHours(22, 2), DailyHoursFlow.current(flow))
        command!!.undo()
        assertEquals(before, flow.plainText())
        command.redo()
        assertEquals(after, flow.plainText())
    }

    @Test fun repeatedChangesKeepEntriesOutsideTheNewHours() {
        val template = File("src/main/assets/md_templates/daily-timetable.md").readText()
            .replace("| 06:00 | |", "| 06:00 | Breakfast |")
            .replace("| 12:00 | |", "| 12:00 | Meeting |")
        val flow = MarkdownSource(template).flow()
        val original = flow.plainText()
        val first = DailyHoursFlow.change(flow, DailyHours(22, 2))!!
        val overnight = flow.plainText()
        assertTrue(overnight.contains("Breakfast"))
        assertTrue(overnight.contains("Meeting"))
        val second = DailyHoursFlow.change(flow, DailyHours(8, 18))!!
        assertTrue(flow.plainText().contains("Breakfast"))
        assertTrue(flow.plainText().contains("Meeting"))
        second.undo()
        assertEquals(overnight, flow.plainText())
        first.undo()
        assertEquals(original, flow.plainText())
    }

    @Test fun changingTheStartHourReordersFilledRowsWithoutLosingTheirPlans() {
        val template = File("src/main/assets/md_templates/daily-timetable.md").readText()
        val overnight = DailyHoursMarkdown.fill(template, DailyHours(22, 2))
            .replace("| 22:00 | |", "| 22:00 | Start shift |")
            .replace("| 01:00 | |", "| 01:00 | Break |")
        val flow = MarkdownSource(overnight).flow()
        val before = flow.plainText()
        val change = DailyHoursFlow.change(flow, DailyHours(0, 23))!!
        val after = flow.plainText()
        val table = flow.paragraphs.firstNotNullOf { it.table }
        val block = com.xnotes.core.text.CellIndex(flow.paragraphs).blockOf(table)!!
        val times = (1 until block.rows).map { flow.paragraphs[block.cellFirstPara(it, 0)].plainText() }
        assertEquals((0..23).map { DailyHours.hourLabel(it) }, times)
        fun planAt(hour: Int): String {
            val row = times.indexOf(DailyHours.hourLabel(hour)) + 1
            return flow.paragraphs[block.cellFirstPara(row, 1)].plainText()
        }
        assertEquals("Start shift", planAt(22))
        assertEquals("Break", planAt(1))
        change.undo()
        assertEquals(before, flow.plainText())
        change.redo()
        assertEquals(after, flow.plainText())
    }

    @Test fun handwrittenHoursPreserveOtherPageSettings() {
        val original = PageStyle(template = "daily", spacing = 40.0, params = mapOf("water" to 3.0))
        val updated = DailyTemplateHours.apply(original, DailyHours(22, 2))
        assertEquals(DailyHours(22, 2), DailyTemplateHours.read(updated.params.orEmpty()))
        assertEquals(3.0, updated.params?.get("water"))
        assertEquals(original.spacing, updated.spacing)
        assertEquals(original.template, updated.template)
        assertTrue(DailyTemplateHours.hasOverride(updated))
    }

    @Test fun handwrittenTimetableAcceptsOvernightParameters() {
        val template = TemplateReader.read(File("src/main/assets/templates/examples/daily-timetable.xtemplate").readText())
        assertNotNull(template.param("wakeHour"))
        assertNotNull(template.param("sleepHour"))
        val ink = Rgba(0, 0, 0)
        val out = TemplateEval().evaluate(template, TemplatePage(
            210.0, 297.0, ink = ink, accent = ink,
            values = TemplateValues(mapOf("wakeHour" to 22.0, "sleepHour" to 2.0)),
        ))
        assertTrue(out.layers.isNotEmpty())
    }
}
