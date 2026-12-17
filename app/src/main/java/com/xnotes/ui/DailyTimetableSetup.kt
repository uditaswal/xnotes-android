package com.xnotes.ui

import android.content.Context
import com.xnotes.core.calendar.DailyHoursMarkdown
import com.xnotes.core.calendar.DailyNames
import com.xnotes.core.model.PageStyle
import com.xnotes.platform.TemplateLibrary
import java.time.LocalDate

/** A dated note uses that date's hours. Other new notes use today's hours. */
private fun timetableDate(name: String): LocalDate =
    DailyNames.dateOf(name.removeSuffix(".xnote").removeSuffix(".md") + ".md") ?: LocalDate.now()

internal fun dailyMarkdownHours(context: Context, name: String, text: String): String =
    DailyHoursMarkdown.fill(text, DailySettings(context).hoursPlan().forDate(timetableDate(name)))

/** Copy the chosen bounds into the note's own template settings at creation. */
internal fun dailyTimetableStyle(context: Context, name: String, style: PageStyle): PageStyle {
    val template = style.template?.let(TemplateLibrary::entry)?.template ?: return style
    if (template.id != "xnotes.pro.daily-timetable") return style
    val hours = DailySettings(context).hoursPlan().forDate(timetableDate(name))
    val defaults = mapOf("wakeHour" to hours.wake.toDouble(), "sleepHour" to hours.sleep.toDouble())
    return style.copy(params = defaults + style.params.orEmpty())
}
