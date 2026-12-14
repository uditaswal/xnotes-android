package com.xnotes.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.xnotes.R
import com.xnotes.core.calendar.CalendarEntry
import com.xnotes.core.calendar.CalendarKind
import com.xnotes.core.calendar.IcsWriter
import com.xnotes.platform.TaskReminder
import com.xnotes.platform.TaskReminders
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Minutes before a timed entry that an exported alarm sounds. */
private const val ALARM_MINUTES = 15

/** The hour an all-day task's own reminder fires. */
private val REMINDER_TIME: LocalTime = LocalTime.of(9, 0)

/**
 * Writes [entries] to an `.ics` file and hands it to the phone's calendar app: `ACTION_VIEW` first,
 * which is what opens the import screen, and the share sheet when no app takes that. Nothing is
 * read or written in the calendar itself, so no permission is needed. With [remind], the file
 * carries an alarm for each entry, and tasks that have an id also get an xnotes reminder.
 * Returns false when nothing could be written or no app could take it.
 */
internal suspend fun exportCalendar(context: Context, entries: List<CalendarEntry>, remind: Boolean): Boolean {
    if (entries.isEmpty()) return false
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val options = IcsWriter.Options(alarmMinutesBefore = if (remind) ALARM_MINUTES else null)
            val text = IcsWriter.calendar(entries, Instant.now(), options)
            val directory = File(context.cacheDir, "share/calendar").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            val folder = File(directory, UUID.randomUUID().toString()).apply { mkdir() }
            File(folder, "xnotes-calendar.ics").apply { writeText(text, Charsets.UTF_8) }
        }.getOrNull()
    } ?: return false
    if (remind) withContext(Dispatchers.IO) { remindTasks(context, entries) }
    return runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "text/calendar")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(view)
        } catch (_: ActivityNotFoundException) {
            val send = Intent(Intent.ACTION_SEND).setType("text/calendar")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            context.startActivity(
                Intent.createChooser(send, context.getString(R.string.calendar_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }.isSuccess
}

/** The existing task reminders, for each future, open task that carries a `🆔` and so can be keyed. */
private fun remindTasks(context: Context, entries: List<CalendarEntry>) {
    val reminders = TaskReminders(context.applicationContext)
    if (!reminders.allowed()) return
    val today = LocalDate.now()
    for (entry in entries) {
        val id = entry.taskId ?: continue
        if (entry.kind != CalendarKind.TASK || entry.done || entry.date.isBefore(today)) continue
        runCatching { reminders.saveIfCurrent(TaskReminder(entry.noteUri, entry.noteName, id, entry.date, REMINDER_TIME)) }
    }
}
