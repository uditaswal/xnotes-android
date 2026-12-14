package com.xnotes.core.calendar

import com.xnotes.core.tasks.TaskParser
import java.time.LocalDate
import java.time.LocalTime

/**
 * Finds the dates in a note: that it is a daily note, the due dates of its tasks (the `📅` ones),
 * and frontmatter properties whose value is a date, such as `hearing: 2026-12-20` or
 * `hearing: 2026-12-20 09:30`.
 */
object DateGather {
    private val propertyLine = Regex("""^([A-Za-z0-9_][A-Za-z0-9_ .-]*?)\s*:\s*(.*?)\s*$""")
    private val dateValue = Regex("""^(\d{4}-\d{2}-\d{2})(?:[T ](\d{2}):(\d{2}))?(?:[:\d.]*)?(?:Z|[+-]\d{2}:?\d{2})?$""")

    /** Properties the app or other tools stamp on every note, which are not events. */
    private val bookkeeping = setOf("created", "modified", "updated", "last-modified", "date-created", "date-modified")

    /** A date found in frontmatter. */
    data class Property(val key: String, val date: LocalDate, val time: LocalTime?)

    /** Everything dated in one note. [markdown] may be null when the note could not be read. */
    fun fromNote(uri: String, name: String, markdown: String?): List<CalendarEntry> {
        val stem = name.substringBeforeLast('.')
        val out = mutableListOf<CalendarEntry>()
        DailyNames.dateOf(name)?.let { out += CalendarEntry(it, CalendarKind.DAILY, stem, uri, name) }
        if (markdown.isNullOrEmpty()) return out
        for (task in TaskParser.parse(markdown)) {
            val due = task.due ?: continue
            out += CalendarEntry(
                due, CalendarKind.TASK, task.text.ifBlank { stem }, uri, name,
                done = task.checked, taskId = task.id,
            )
        }
        for (p in properties(markdown)) {
            out += CalendarEntry(p.date, CalendarKind.PROPERTY, "${p.key}: $stem", uri, name, p.time, detail = p.key)
        }
        return out
    }

    /** Top-level frontmatter keys whose value starts with a real date. */
    fun properties(markdown: String): List<Property> {
        val lines = markdown.removePrefix("﻿").lineSequence().map { it.trimEnd('\r') }.iterator()
        if (!lines.hasNext() || lines.next().trim() != "---") return emptyList()
        val out = mutableListOf<Property>()
        while (lines.hasNext()) {
            val line = lines.next()
            if (line.trim() == "---" || line.trim() == "...") return out
            if (line.isEmpty() || line[0] == ' ' || line[0] == '\t' || line[0] == '#' || line[0] == '-') continue
            val match = propertyLine.matchEntire(line) ?: continue
            val key = match.groupValues[1].trim()
            if (key.lowercase() in bookkeeping) continue
            val raw = match.groupValues[2].trim().trim('"', '\'')
            val found = dateValue.matchEntire(raw) ?: continue
            val date = runCatching { LocalDate.parse(found.groupValues[1]) }.getOrNull() ?: continue
            val time = if (found.groupValues[2].isEmpty()) null
            else runCatching { LocalTime.of(found.groupValues[2].toInt(), found.groupValues[3].toInt()) }.getOrNull()
            out += Property(key, date, time)
        }
        return emptyList() // never closed: not frontmatter
    }

    /** Entries by day, each day's list sorted by kind (daily note first), time, then title. */
    fun byDay(entries: Collection<CalendarEntry>): Map<LocalDate, List<CalendarEntry>> =
        entries.groupBy { it.date }.mapValues { (_, day) ->
            day.sortedWith(compareBy<CalendarEntry>({ it.kind.ordinal }, { it.time ?: LocalTime.MIN }, { it.title.lowercase() }))
        }

    /** The entries from [from] on, soonest first, at most [limit] of them. */
    fun upcoming(entries: Collection<CalendarEntry>, from: LocalDate, limit: Int = 500): List<CalendarEntry> =
        entries.filter { !it.date.isBefore(from) && it.kind != CalendarKind.DAILY && !it.done }
            .sortedWith(compareBy<CalendarEntry>({ it.date }, { it.time ?: LocalTime.MIN }, { it.title.lowercase() }))
            .take(limit)
}
