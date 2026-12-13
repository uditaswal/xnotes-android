package com.xnotes.core.timelog

/**
 * One block of billable or tracked time: what it was for, when it ran, and how it is billed.
 * Times are epoch milliseconds; [end] is null while the timer is still running.
 */
data class TimeEntry(
    val id: Long,
    val matter: String,
    val description: String,
    val start: Long,
    val end: Long? = null,
    val billable: Boolean = true,
) {
    /** Milliseconds elapsed, counting a running entry up to [now]. */
    fun durationMs(now: Long): Long = ((end ?: now) - start).coerceAtLeast(0)
}

/**
 * The list of time entries and the sums a time sheet needs.
 *
 * Billing is in tenths of an hour, rounded up, the convention most firms use; [increment] can be
 * changed to quarters (0.25) or whole minutes. The log is plain data so it stores as Markdown or
 * JSON beside the notes.
 */
class TimeLog(entries: List<TimeEntry> = emptyList()) {
    private val items = entries.toMutableList()
    val entries: List<TimeEntry> get() = items

    /** The entry whose timer is running, if any. */
    fun running(): TimeEntry? = items.firstOrNull { it.end == null }

    /** Start a timer on [matter], stopping any timer already running so only one runs at a time. */
    fun start(matter: String, description: String, now: Long): TimeEntry {
        stop(now)
        val entry = TimeEntry((items.maxOfOrNull { it.id } ?: 0) + 1, matter, description, now)
        items.add(entry)
        return entry
    }

    /** Stop the running timer, returning the finished entry. */
    fun stop(now: Long): TimeEntry? {
        val i = items.indexOfFirst { it.end == null }
        if (i < 0) return null
        val done = items[i].copy(end = now.coerceAtLeast(items[i].start))
        items[i] = done
        return done
    }

    fun remove(id: Long) {
        items.removeAll { it.id == id }
    }

    /** Hours to bill for [ms], rounded up to the next [increment] of an hour. */
    fun billedHours(ms: Long, increment: Double = 0.1): Double {
        if (ms <= 0) return 0.0
        val hours = ms / 3_600_000.0
        val units = Math.ceil(hours / increment - 1e-9)
        return Math.round(units * increment * 1000) / 1000.0
    }

    /** Billable hours per matter, entries counted one by one so each rounds on its own. */
    fun hoursByMatter(now: Long, increment: Double = 0.1): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        for (e in items) if (e.billable) {
            out[e.matter] = (out[e.matter] ?: 0.0) + billedHours(e.durationMs(now), increment)
        }
        return out.mapValues { Math.round(it.value * 1000) / 1000.0 }
    }

    /** The time sheet as a Markdown table, ready to paste into a note. */
    fun toMarkdown(now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), increment: Double = 0.1): String {
        val day = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val sb = StringBuilder("| Date | Matter | Description | Hours |\n|---|---|---|---|\n")
        for (e in items.sortedBy { it.start }) {
            val date = java.time.Instant.ofEpochMilli(e.start).atZone(zone).format(day)
            val hours = if (e.billable) "%.1f".format(billedHours(e.durationMs(now), increment)) else "–"
            sb.append("| ").append(date).append(" | ").append(esc(e.matter)).append(" | ").append(esc(e.description)).append(" | ").append(hours).append(" |\n")
        }
        return sb.toString()
    }

    private fun esc(s: String) = s.replace("|", "\\|").replace("\n", " ")
}
