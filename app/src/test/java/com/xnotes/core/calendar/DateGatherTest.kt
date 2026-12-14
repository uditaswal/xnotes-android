package com.xnotes.core.calendar

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateGatherTest {
    private val uri = "content://notes/Case.md"

    @Test fun aDailyNoteIsRecognisedByItsName() {
        val out = DateGather.fromNote(uri, "2026-12-14.md", null)
        assertEquals(1, out.size)
        assertEquals(CalendarKind.DAILY, out.single().kind)
        assertEquals(LocalDate.of(2026, 12, 14), out.single().date)
        assertTrue(DateGather.fromNote(uri, "Case.md", null).isEmpty())
        assertNull(DailyNames.dateOf("2026-13-45.md"))
        assertNull(DailyNames.dateOf("2026-12-14 plan.md"))
    }

    @Test fun readsTaskDueDatesAndIgnoresOtherDates() {
        val md = "- [ ] File the reply 🆔 abc 📅 2026-12-21\n- [x] Old thing 📅 2026-12-01\n- [ ] No date\n- [ ] Starts 🛫 2026-12-30\n"
        val out = DateGather.fromNote(uri, "Case.md", md)
        assertEquals(2, out.size)
        val open = out.first { !it.done }
        assertEquals("File the reply", open.title)
        assertEquals(LocalDate.of(2026, 12, 21), open.date)
        assertEquals("abc", open.taskId)
        assertEquals(CalendarKind.TASK, open.kind)
        assertTrue(out.first { it.done }.done)
    }

    @Test fun readsDatedFrontmatterProperties() {
        val md = "---\ntitle: Smith v Jones\nhearing: 2026-12-20\nfiling: \"2026-12-22 14:30\"\ncreated: 2026-01-01\nstatus: open\n---\nBody 2026-12-25\n"
        val out = DateGather.fromNote(uri, "Case.md", md).filter { it.kind == CalendarKind.PROPERTY }
        assertEquals(listOf("hearing", "filing"), out.map { it.detail })
        assertEquals(LocalDate.of(2026, 12, 20), out[0].date)
        assertNull(out[0].time)
        assertEquals(LocalDate.of(2026, 12, 22), out[1].date)
        assertEquals(LocalTime.of(14, 30), out[1].time)
        assertEquals("hearing: Case", out[0].title)
    }

    @Test fun acceptsIsoTimestampsAndIgnoresBadDates() {
        val md = "---\nhearing: 2026-12-20T09:30:00Z\nbad: 2026-02-31\nlist:\n  - 2026-12-01\nword: tomorrow\n---\n"
        val props = DateGather.properties(md)
        assertEquals(1, props.size)
        assertEquals(LocalTime.of(9, 30), props.single().time)
    }

    @Test fun noFrontmatterOrAnUnclosedOneGivesNoProperties() {
        assertTrue(DateGather.properties("hearing: 2026-12-20\n").isEmpty())
        assertTrue(DateGather.properties("---\nhearing: 2026-12-20\n").isEmpty())
        assertTrue(DateGather.properties("").isEmpty())
    }

    @Test fun tasksInsideFrontmatterAreNotCounted() {
        val md = "---\nhearing: 2026-12-20\n---\n- [ ] Real 📅 2026-12-21\n"
        assertEquals(2, DateGather.fromNote(uri, "Case.md", md).size)
    }

    @Test fun groupsByDayWithTheDailyNoteFirst() {
        val day = LocalDate.of(2026, 12, 14)
        val entries = listOf(
            CalendarEntry(day, CalendarKind.TASK, "zeta", uri, "a.md"),
            CalendarEntry(day, CalendarKind.PROPERTY, "timed", uri, "a.md", LocalTime.of(8, 0)),
            CalendarEntry(day, CalendarKind.DAILY, "2026-12-14", "content://d", "2026-12-14.md"),
            CalendarEntry(day, CalendarKind.TASK, "alpha", uri, "a.md"),
        )
        val grouped = DateGather.byDay(entries)
        assertEquals(listOf("2026-12-14", "alpha", "zeta", "timed"), grouped.getValue(day).map { it.title })
    }

    @Test fun upcomingSkipsThePastDoneTasksAndDailyNotes() {
        val today = LocalDate.of(2026, 12, 14)
        val entries = listOf(
            CalendarEntry(today.minusDays(1), CalendarKind.TASK, "past", uri, "a.md"),
            CalendarEntry(today, CalendarKind.TASK, "done", uri, "a.md", done = true),
            CalendarEntry(today, CalendarKind.DAILY, "daily", uri, "d.md"),
            CalendarEntry(today.plusDays(2), CalendarKind.TASK, "later", uri, "a.md"),
            CalendarEntry(today, CalendarKind.PROPERTY, "now", uri, "a.md"),
        )
        assertEquals(listOf("now", "later"), DateGather.upcoming(entries, today).map { it.title })
    }
}
