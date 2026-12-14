package com.xnotes.core.calendar

import java.time.LocalDate
import java.time.LocalTime

/** Why a day carries an entry: a daily note, a task's due date, or a dated note property. */
enum class CalendarKind { DAILY, TASK, PROPERTY }

/**
 * One thing that happens on a day, found in a note. [time] is null for an all-day entry. [detail]
 * is the property name for a [CalendarKind.PROPERTY]. [taskId] is the task's `🆔` when it has one,
 * which is what a task reminder is keyed by.
 */
data class CalendarEntry(
    val date: LocalDate,
    val kind: CalendarKind,
    val title: String,
    val noteUri: String,
    val noteName: String,
    val time: LocalTime? = null,
    val detail: String? = null,
    val done: Boolean = false,
    val taskId: String? = null,
)
