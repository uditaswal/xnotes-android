package com.xnotes.core.calendar

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Writes an iCalendar (RFC 5545) file that any phone calendar can import. There is no sync and no
 * permission: the file is handed over and the other app does the rest.
 */
object IcsWriter {
    /** How a timed event's clock time is written: as UTC (`...Z`) or as floating local time. */
    enum class TimeMode { UTC, FLOATING }

    /**
     * [alarmMinutesBefore] adds a display alarm that long before a timed event, and at 09:00 on
     * the day of an all-day one; null adds none. A timed event lasts [durationMinutes].
     */
    data class Options(
        val zone: ZoneId = ZoneId.systemDefault(),
        val mode: TimeMode = TimeMode.UTC,
        val alarmMinutesBefore: Int? = null,
        val durationMinutes: Int = 60,
    )

    private val day = DateTimeFormatter.BASIC_ISO_DATE
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val local = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** The whole file, with CRLF line ends and lines folded at 75 octets. */
    fun calendar(entries: List<CalendarEntry>, now: Instant, options: Options = Options()): String {
        val lines = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//xnotes//Calendar//EN", "CALSCALE:GREGORIAN")
        for (entry in entries) event(entry, now, options, lines)
        lines += "END:VCALENDAR"
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    private fun event(entry: CalendarEntry, now: Instant, o: Options, out: MutableList<String>) {
        out += "BEGIN:VEVENT"
        out += "UID:${uid(entry)}"
        out += "DTSTAMP:${stamp.format(now)}"
        val time = entry.time
        if (time == null) {
            out += "DTSTART;VALUE=DATE:${day.format(entry.date)}"
            out += "DTEND;VALUE=DATE:${day.format(entry.date.plusDays(1))}"
        } else {
            val start = entry.date.atTime(time)
            val end = start.plusMinutes(o.durationMinutes.toLong())
            if (o.mode == TimeMode.UTC) {
                out += "DTSTART:${stamp.format(start.atZone(o.zone).toInstant())}"
                out += "DTEND:${stamp.format(end.atZone(o.zone).toInstant())}"
            } else {
                out += "DTSTART:${local.format(start)}"
                out += "DTEND:${local.format(end)}"
            }
        }
        out += "SUMMARY:${escape(entry.title)}"
        out += "DESCRIPTION:${escape(describe(entry))}"
        o.alarmMinutesBefore?.let { before ->
            out += "BEGIN:VALARM"
            out += "ACTION:DISPLAY"
            out += "DESCRIPTION:${escape(entry.title)}"
            out += if (time == null) "TRIGGER:PT9H" else "TRIGGER:-PT${before.coerceAtLeast(0)}M"
            out += "END:VALARM"
        }
        out += "END:VEVENT"
    }

    private fun describe(entry: CalendarEntry): String = when (entry.kind) {
        CalendarKind.TASK -> "Task in ${entry.noteName}"
        CalendarKind.PROPERTY -> "${entry.detail.orEmpty()} in ${entry.noteName}"
        CalendarKind.DAILY -> entry.noteName
    }

    /** The same entry always gets the same UID, so importing twice updates rather than duplicates. */
    fun uid(entry: CalendarEntry): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("${entry.noteUri}\n${entry.kind}\n${entry.title}\n${entry.date}\n${entry.time}".toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + "@xnotes"
    }

    /** Text values: backslash, semicolon, comma and line breaks are escaped. */
    fun escape(text: String): String = buildString {
        for (c in text) when (c) {
            '\\' -> append("\\\\")
            ';' -> append("\\;")
            ',' -> append("\\,")
            '\n' -> append("\\n")
            '\r' -> Unit
            else -> append(c)
        }
    }

    /** Folds [line] so no line is over 75 octets, never cutting inside a character; continuations begin with a space. */
    fun fold(line: String): String {
        if (line.toByteArray(StandardCharsets.UTF_8).size <= 75) return line
        val out = StringBuilder()
        var octets = 0
        var limit = 75
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val chars = Character.charCount(cp)
            val size = String(Character.toChars(cp)).toByteArray(StandardCharsets.UTF_8).size
            if (octets + size > limit) {
                out.append("\r\n ")
                octets = 0
                limit = 74 // the leading space counts
            }
            out.appendCodePoint(cp)
            octets += size
            i += chars
        }
        return out.toString()
    }
}
