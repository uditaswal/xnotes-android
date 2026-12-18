package com.xnotes.core.calendar

import com.xnotes.core.model.PageStyle

/** Hours stored in a handwritten timetable's template settings. */
object DailyTemplateHours {
    fun read(params: Map<String, Double>): DailyHours {
        fun hour(key: String, fallback: Int) = params[key]?.takeIf {
            it.isFinite() && it >= 0 && it <= 23 && it == it.toInt().toDouble()
        }?.toInt() ?: fallback
        return runCatching { DailyHours(hour("wakeHour", 6), hour("sleepHour", 22)) }.getOrDefault(DailyHours())
    }

    /** Keep other template settings when changing the timetable's hours. */
    fun apply(style: PageStyle, hours: DailyHours): PageStyle = style.copy(
        params = style.params.orEmpty() + mapOf(
            "wakeHour" to hours.wake.toDouble(), "sleepHour" to hours.sleep.toDouble(),
        ),
    )

    fun hasOverride(style: PageStyle): Boolean =
        style.params?.keys?.any { it == "wakeHour" || it == "sleepHour" } == true
}
