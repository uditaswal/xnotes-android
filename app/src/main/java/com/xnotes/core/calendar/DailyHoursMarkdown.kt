package com.xnotes.core.calendar

/** Fills the bundled daily timetable before a new note is written. */
object DailyHoursMarkdown {
    private val schedule = Regex("""(?m)^Waking hours 06:00–22:00\n\n\| Time \| Plan \|\n\| --- \| --- \|\n(?:\| [0-9]{2}:00 \| \|\n)+""")

    fun fill(template: String, hours: DailyHours): String {
        val match = schedule.find(template) ?: return template
        val replacement = buildString {
            append("Waking hours ${hours.label()}\n\n| Time | Plan |\n| --- | --- |\n")
            hours.hours().forEach { append("| ${DailyHours.hourLabel(it)} | |\n") }
        }
        return template.replaceRange(match.range, replacement)
    }
}
