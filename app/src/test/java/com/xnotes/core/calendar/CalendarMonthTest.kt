package com.xnotes.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarMonthTest {
    @Test fun december2026StartsOnATuesdayAndNeedsFiveMondayFirstWeeks() {
        val weeks = CalendarMonth.weeks(YearMonth.of(2026, 12), DayOfWeek.MONDAY)
        assertEquals(5, weeks.size)
        assertEquals(LocalDate.of(2026, 11, 30), weeks.first().first())
        assertEquals(LocalDate.of(2027, 1, 3), weeks.last().last())
        assertTrue(weeks.all { it.size == 7 })
    }

    @Test fun aSundayFirstWeekPadsDifferently() {
        val weeks = CalendarMonth.weeks(YearMonth.of(2026, 12), DayOfWeek.SUNDAY)
        assertEquals(LocalDate.of(2026, 11, 29), weeks.first().first())
    }

    @Test fun aMonthStartingOnTheFirstDayHasNoLeadingPadding() {
        val weeks = CalendarMonth.weeks(YearMonth.of(2026, 6), DayOfWeek.MONDAY) // 1 June 2026 is a Monday
        assertEquals(LocalDate.of(2026, 6, 1), weeks.first().first())
    }

    @Test fun aLongMonthCanNeedSixWeeks() {
        // March 2026 starts on a Sunday, so a Monday-first grid reaches a sixth week.
        assertEquals(6, CalendarMonth.weeks(YearMonth.of(2026, 3), DayOfWeek.MONDAY).size)
    }

    @Test fun everyDayOfTheMonthAppearsOnce() {
        val month = YearMonth.of(2028, 2)
        val days = CalendarMonth.weeks(month, DayOfWeek.MONDAY).flatten().filter { YearMonth.from(it) == month }
        assertEquals(29, days.size)
        assertEquals(days.distinct(), days)
    }

    @Test fun weekdayHeadersStartAtTheFirstDay() {
        assertEquals(DayOfWeek.WEDNESDAY, CalendarMonth.weekdays(DayOfWeek.WEDNESDAY).first())
        assertEquals(DayOfWeek.TUESDAY, CalendarMonth.weekdays(DayOfWeek.WEDNESDAY).last())
    }
}
