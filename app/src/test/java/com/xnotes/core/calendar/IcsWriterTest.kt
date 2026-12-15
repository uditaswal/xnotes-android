package com.xnotes.core.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IcsWriterTest {
    private val now = Instant.parse("2026-12-14T08:00:00Z")
    private val zone = ZoneId.of("Asia/Kolkata") // UTC+05:30

    private fun entry(
        title: String = "File the reply",
        time: LocalTime? = null,
        date: LocalDate = LocalDate.of(2026, 12, 20),
        kind: CalendarKind = CalendarKind.TASK,
    ) = CalendarEntry(date, kind, title, "content://notes/a.md", "a.md", time)

    /** Unfolds the file and splits it into content lines, as a calendar app reads it. */
    private fun lines(text: String): List<String> = text.replace("\r\n ", "").split("\r\n").filter { it.isNotEmpty() }

    @Test fun wrapsEventsInACalendarWithCrlfLineEnds() {
        val text = IcsWriter.calendar(listOf(entry()), now, IcsWriter.Options(zone))
        assertTrue(text.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"))
        assertTrue(text.endsWith("END:VEVENT\r\nEND:VCALENDAR\r\n"))
        assertFalse(text.replace("\r\n", "").contains('\n'))
        val l = lines(text)
        assertEquals(1, l.count { it == "BEGIN:VEVENT" })
        assertTrue(l.contains("PRODID:-//xnotes//Calendar//EN"))
        assertTrue(l.contains("DTSTAMP:20261214T080000Z"))
    }

    @Test fun anAllDayEventUsesDateValuesAndEndsTheNextDay() {
        val l = lines(IcsWriter.calendar(listOf(entry()), now, IcsWriter.Options(zone)))
        assertTrue(l.contains("DTSTART;VALUE=DATE:20261220"))
        assertTrue(l.contains("DTEND;VALUE=DATE:20261221"))
    }

    @Test fun anAllDayEventAtTheEndOfAMonthEndsInTheNextOne() {
        val l = lines(IcsWriter.calendar(listOf(entry(date = LocalDate.of(2026, 12, 31))), now))
        assertTrue(l.contains("DTEND;VALUE=DATE:20270101"))
    }

    @Test fun aTimedEventIsWrittenInUtcByDefault() {
        val l = lines(IcsWriter.calendar(listOf(entry(time = LocalTime.of(9, 30))), now, IcsWriter.Options(zone)))
        assertTrue(l.contains("DTSTART:20261220T040000Z")) // 09:30 at +05:30
        assertTrue(l.contains("DTEND:20261220T050000Z"))
    }

    @Test fun aTimedEventCanBeFloatingLocalTime() {
        val options = IcsWriter.Options(zone, IcsWriter.TimeMode.FLOATING, durationMinutes = 90)
        val l = lines(IcsWriter.calendar(listOf(entry(time = LocalTime.of(9, 30))), now, options))
        assertTrue(l.contains("DTSTART:20261220T093000"))
        assertTrue(l.contains("DTEND:20261220T110000"))
    }

    @Test fun escapesTextValues() {
        assertEquals("a\\;b\\,c\\\\d\\ne", IcsWriter.escape("a;b,c\\d\ne"))
        val l = lines(IcsWriter.calendar(listOf(entry(title = "Smith; Jones, LLP")), now))
        assertTrue(l.contains("SUMMARY:Smith\\; Jones\\, LLP"))
    }

    @Test fun foldsLongLinesAt75OctetsWithoutCuttingCharacters() {
        val long = "SUMMARY:" + "é".repeat(100) // two octets each
        val folded = IcsWriter.fold(long)
        for (physical in folded.split("\r\n")) {
            assertTrue(physical.toByteArray(Charsets.UTF_8).size <= 75)
        }
        assertTrue(folded.split("\r\n").drop(1).all { it.startsWith(" ") })
        assertEquals(long, folded.replace("\r\n ", ""))
    }

    @Test fun aShortLineIsLeftAlone() {
        assertEquals("SUMMARY:Short", IcsWriter.fold("SUMMARY:Short"))
        val exactly75 = "X".repeat(75)
        assertEquals(exactly75, IcsWriter.fold(exactly75))
        assertEquals("X".repeat(75) + "\r\n X", IcsWriter.fold("X".repeat(76)))
    }

    @Test fun everyPhysicalLineOfAFileIsAtMost75Octets() {
        val title = "Hearing before the Honourable Court of Appeal in the matter of Aswal v. Singh ✓ ".repeat(3)
        val text = IcsWriter.calendar(listOf(entry(title = title, time = LocalTime.NOON)), now)
        for (physical in text.split("\r\n")) assertTrue(physical.toByteArray(Charsets.UTF_8).size <= 75)
        assertTrue(lines(text).any { it == "SUMMARY:" + IcsWriter.escape(title) })
    }

    @Test fun anAlarmIsAddedOnlyWhenAsked() {
        val plain = lines(IcsWriter.calendar(listOf(entry(time = LocalTime.NOON)), now))
        assertFalse(plain.contains("BEGIN:VALARM"))
        val timed = lines(IcsWriter.calendar(listOf(entry(time = LocalTime.NOON)), now, IcsWriter.Options(alarmMinutesBefore = 15)))
        assertTrue(timed.contains("BEGIN:VALARM"))
        assertTrue(timed.contains("TRIGGER:-PT15M"))
        val allDay = lines(IcsWriter.calendar(listOf(entry()), now, IcsWriter.Options(alarmMinutesBefore = 15)))
        assertTrue(allDay.contains("TRIGGER:PT9H")) // 09:00 on the day itself
    }

    @Test fun theUidIsStableAndDiffersBetweenEntries() {
        val a = entry()
        assertEquals(IcsWriter.uid(a), IcsWriter.uid(entry()))
        assertTrue(IcsWriter.uid(a) != IcsWriter.uid(entry(title = "Other")))
        assertTrue(IcsWriter.uid(a).endsWith("@xnotes"))
    }

    @Test fun anEmptyListStillMakesAValidCalendar() {
        val text = IcsWriter.calendar(emptyList(), now)
        assertEquals(listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//xnotes//Calendar//EN", "CALSCALE:GREGORIAN", "END:VCALENDAR"), lines(text))
    }
}
