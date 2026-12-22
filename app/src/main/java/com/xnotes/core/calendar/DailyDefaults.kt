package com.xnotes.core.calendar

/** Selects daily-note defaults without removing date-specific schedules. */
object DailyDefaults {
    fun keysToReset(keys: Set<String>): Set<String> = keys.filterTo(mutableSetOf()) {
        it == "folder" || it == "template" || it == "hours.default" || it.startsWith("hours.weekday.")
    }
}
