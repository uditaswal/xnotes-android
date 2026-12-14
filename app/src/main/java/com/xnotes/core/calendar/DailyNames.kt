package com.xnotes.core.calendar

import java.time.LocalDate

/** How a daily note is named and where it lives: `Daily/2026-12-14.md`. */
object DailyNames {
    const val DEFAULT_FOLDER = "Daily"
    const val DEFAULT_TEMPLATE = "daily-timetable.md"

    private val stem = Regex("""(\d{4}-\d{2}-\d{2})""")

    /** `2026-12-14.md`. */
    fun fileName(date: LocalDate): String = "$date.md"

    /** The date a file name stands for, or null when it is not `yyyy-MM-dd.md` of a real day. */
    fun dateOf(name: String): LocalDate? {
        if (!name.endsWith(".md", ignoreCase = true)) return null
        val base = name.dropLast(3)
        if (!stem.matches(base)) return null
        return runCatching { LocalDate.parse(base) }.getOrNull()
    }

    /**
     * The folder names of a path typed in Preferences, such as `Journal/Daily`. Blank parts, `.`
     * and `..` are dropped so the path can only reach down from the notes folder. An empty answer
     * puts daily notes in the notes folder itself.
     */
    fun folderParts(raw: String): List<String> =
        raw.split('/', '\\').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }
}
