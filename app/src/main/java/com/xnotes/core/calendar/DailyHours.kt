package com.xnotes.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate

/** Hourly timetable bounds. A bedtime before waking time crosses midnight. */
data class DailyHours(val wake: Int = 6, val sleep: Int = 22) {
    init {
        require(wake in 0..23 && sleep in 0..23 && wake != sleep)
    }

    /** Includes both the waking and bedtime rows. */
    fun hours(): List<Int> = (0..((sleep - wake + 24) % 24)).map { (wake + it) % 24 }

    fun label(): String = "${hourLabel(wake)}–${hourLabel(sleep)}"

    companion object {
        fun hourLabel(hour: Int): String = "%02d:00".format(java.util.Locale.ROOT, hour)
        fun parse(value: String?): DailyHours? {
            val parts = value?.split(',') ?: return null
            if (parts.size != 2) return null
            val wake = parts[0].toIntOrNull() ?: return null
            val sleep = parts[1].toIntOrNull() ?: return null
            return runCatching { DailyHours(wake, sleep) }.getOrNull()
        }
    }

    fun encode(): String = "$wake,$sleep"
}

/** A date overrides its weekday, which overrides the reusable default. */
data class DailyHoursPlan(
    val default: DailyHours = DailyHours(),
    val weekdays: Map<DayOfWeek, DailyHours> = emptyMap(),
    val dates: Map<LocalDate, DailyHours> = emptyMap(),
) {
    fun forDate(date: LocalDate): DailyHours = dates[date] ?: weekdays[date.dayOfWeek] ?: default
}
