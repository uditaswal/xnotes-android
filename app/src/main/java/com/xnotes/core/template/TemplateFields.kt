package com.xnotes.core.template

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Fills the `{{...}}` fields of a typed-note template when a note is made from it, so a daily
 * page opens already dated. A field is a name with an optional whole-day offset: `{{date}}`,
 * `{{weekday+1}}`, `{{weekstart+4}}`.
 *
 * Names: `date` (2026-12-14), `longdate` (Monday, 14 December 2026), `shortdate` (14 Dec),
 * `weekday` (Monday), `weekstart` (the short date of this week's Monday), `time` (09:30),
 * `month`, `year` and `week` (the ISO week number). Only the date-like names take an offset.
 * A field this does not know is left as written, which [unresolved] reports.
 */
object TemplateFields {

    private val FIELD = Regex("""\{\{\s*([a-z_]+)\s*(?:([+-])\s*(\d+))?\s*\}\}""")

    private val OFFSET_NAMES = setOf("date", "longdate", "shortdate", "weekday", "weekstart")
    private val PLAIN_NAMES = setOf("time", "month", "year", "week")

    /** [text] with every known field replaced for the moment [at]. */
    fun fill(text: String, at: LocalDateTime, locale: Locale = Locale.getDefault()): String =
        FIELD.replace(text) { m -> value(m.groupValues[1], offset(m), at, locale) ?: m.value }

    /** The names of fields in [text] that [fill] cannot resolve. */
    fun unresolved(text: String): List<String> =
        FIELD.findAll(text).filter { m ->
            val name = m.groupValues[1]
            val hasOffset = m.groupValues[2].isNotEmpty()
            !(name in OFFSET_NAMES || (name in PLAIN_NAMES && !hasOffset))
        }.map { it.groupValues[1] }.toList()

    private fun offset(m: MatchResult): Long {
        val n = m.groupValues[3].toLongOrNull() ?: return 0
        return if (m.groupValues[2] == "-") -n else n
    }

    private fun value(name: String, days: Long, at: LocalDateTime, locale: Locale): String? {
        fun fmt(d: LocalDateTime, pattern: String) = d.format(DateTimeFormatter.ofPattern(pattern, locale))
        val shifted = at.plusDays(days)
        return when (name) {
            "date" -> fmt(shifted, "yyyy-MM-dd")
            "longdate" -> fmt(shifted, "EEEE, d MMMM yyyy")
            "shortdate" -> fmt(shifted, "d MMM")
            "weekday" -> fmt(shifted, "EEEE")
            "weekstart" -> {
                val back = (at.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong()
                fmt(at.minusDays(back).plusDays(days), "d MMM")
            }
            "time" -> if (days == 0L) fmt(at, "HH:mm") else null
            "month" -> if (days == 0L) fmt(at, "MMMM") else null
            "year" -> if (days == 0L) fmt(at, "yyyy") else null
            "week" -> if (days == 0L) at.get(WeekFields.ISO.weekOfWeekBasedYear()).toString() else null
            else -> null
        }
    }
}
