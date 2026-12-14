package com.xnotes.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** The grid of a month view. */
object CalendarMonth {
    /** The weeks that show [month], each [firstDay] to the day before it, padded with the days of the months beside it. */
    fun weeks(month: YearMonth, firstDay: DayOfWeek): List<List<LocalDate>> {
        val first = month.atDay(1)
        val back = ((first.dayOfWeek.value - firstDay.value) + 7) % 7
        val start = first.minusDays(back.toLong())
        val rows = (back + month.lengthOfMonth() + 6) / 7
        return List(rows) { week -> List(7) { day -> start.plusDays((week * 7 + day).toLong()) } }
    }

    /** The seven day-of-week headers, starting at [firstDay]. */
    fun weekdays(firstDay: DayOfWeek): List<DayOfWeek> = List(7) { firstDay.plus(it.toLong()) }
}
