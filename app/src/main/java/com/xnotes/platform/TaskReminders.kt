package com.xnotes.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.xnotes.R
import com.xnotes.core.tasks.TaskEntry
import com.xnotes.core.tasks.TaskFlow
import com.xnotes.core.text.TextFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal data class TaskReminder(
    val uri: String,
    val name: String,
    val id: String,
    val date: LocalDate,
    val time: LocalTime,
) {
    val key: String get() = taskDigest("$uri\n$id")
    fun atMillis(): Long = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

internal class TaskReminders(private val context: Context) {
    private val store = AtomicFile(File(context.noBackupFilesDir, "task-reminders.json"))
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    fun allowed(): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) && notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun find(uri: String, id: String): TaskReminder? = synchronized(lock) {
        read().firstOrNull { it.uri == uri && it.id == id }
    }

    fun reconcile(uri: String, flow: TextFlow) {
        if (!store.baseFile.exists()) return
        val registrations = synchronized(lock) { read().filter { it.uri == uri } }
        if (registrations.isEmpty()) return
        val tasks = TaskEntry.from(TaskFlow.markdown(flow)).filter { it.id != null }.groupBy { it.id }
        for (reminder in registrations) {
            val task = tasks[reminder.id]?.singleOrNull() ?: continue
            val date = task.due ?: continue
            if (!task.checked && date != reminder.date) synchronized(lock) {
                if (read().any { it == reminder }) save(reminder.copy(date = date))
            }
        }
    }

    fun saveIfCurrent(reminder: TaskReminder): Boolean {
        val markdown = readTaskMarkdown(context.contentResolver, reminder.uri, reminder.name) ?: return false
        val task = TaskEntry.from(markdown).singleOrNull { it.id == reminder.id } ?: return false
        return !task.checked && task.due == reminder.date && save(reminder)
    }

    private fun save(reminder: TaskReminder): Boolean = synchronized(lock) {
        runCatching {
            val old = read()
            val rest = old.filterNot { it.key == reminder.key }
            if (rest.size >= MAX_REMINDERS || reminder.atMillis() <= System.currentTimeMillis()) return false
            write(rest + reminder)
            try {
                schedule(reminder)
            } catch (error: Exception) {
                write(old)
                throw error
            }
            true
        }.getOrDefault(false)
    }

    fun remove(reminder: TaskReminder): Boolean = synchronized(lock) {
        runCatching {
            write(read().filterNot { it.key == reminder.key })
            alarms.cancel(alarm(reminder))
            notifications.cancel(reminder.key, NOTIFICATION_ID)
            true
        }.getOrDefault(false)
    }

    fun restore() {
        val reminders = synchronized(lock) { read() }
        for (reminder in reminders) synchronized(lock) {
            if (read().any { it == reminder }) runCatching { schedule(reminder) }
        }
    }

    fun deliver(key: String) {
        val reminder = synchronized(lock) { read().firstOrNull { it.key == key } } ?: return
        // Re-read the note so completed/deleted tasks and obsolete due dates do not notify.
        val text = readTaskMarkdown(context.contentResolver, reminder.uri, reminder.name)
        val task = text?.let { TaskEntry.from(it).singleOrNull { entry -> entry.id == reminder.id } }
        synchronized(lock) {
            if (read().none { it == reminder }) return
            if (text == null && System.currentTimeMillis() - reminder.atMillis() < RETRY_WINDOW) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + RETRY_DELAY, alarm(reminder))
                return
            }
            val due = task?.due
            if (task != null && !task.checked && due != null) {
                if (due != reminder.date) {
                    if (save(reminder.copy(date = due))) return
                } else if (reminder.atMillis() > System.currentTimeMillis()) {
                    schedule(reminder)
                    return
                }
                if (due == reminder.date && allowed()) {
                    post(reminder, task.title)
                }
            }
            removeAfterDelivery(reminder)
        }
    }

    private fun removeAfterDelivery(reminder: TaskReminder) {
        write(read().filterNot { it.key == reminder.key })
        alarms.cancel(alarm(reminder))
    }

    private fun schedule(reminder: TaskReminder) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
            maxOf(reminder.atMillis(), System.currentTimeMillis()), alarm(reminder))
    }

    private fun alarm(reminder: TaskReminder): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, TaskReminderReceiver::class.java)
            .setAction(ALARM).setData(Uri.Builder().scheme("xnotes-task").authority("reminder").appendPath(reminder.key).build()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("MissingPermission")
    private fun post(reminder: TaskReminder, title: String) {
        val label = context.getString(R.string.task_reminder)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, label, NotificationManager.IMPORTANCE_DEFAULT))
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_pdf)
            .setContentTitle(label)
            .setContentText(title.ifBlank { reminder.name })
            .setStyle(NotificationCompat.BigTextStyle().bigText(title.ifBlank { reminder.name }))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            notification.setContentIntent(PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        notifications.notify(reminder.key, NOTIFICATION_ID, notification.build())
    }

    private fun read(): List<TaskReminder> = runCatching {
        val rows = JSONArray(String(store.readFully(), Charsets.UTF_8))
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            TaskReminder(row.getString("uri"), row.getString("name"), row.getString("id"),
                LocalDate.parse(row.getString("date")), LocalTime.parse(row.getString("time")))
        }
    }.getOrDefault(emptyList())

    private fun write(reminders: List<TaskReminder>) {
        val rows = JSONArray()
        for (r in reminders) rows.put(JSONObject().put("uri", r.uri).put("name", r.name).put("id", r.id)
            .put("date", r.date.toString()).put("time", r.time.toString()))
        store.writeTaskData(rows.toString().toByteArray())
    }

    companion object {
        const val ALARM = "com.xnotes.task.REMINDER"
        private const val CHANNEL = "task-deadlines"
        private const val NOTIFICATION_ID = 1
        private const val MAX_REMINDERS = 100
        private const val RETRY_WINDOW = 24L * 60 * 60 * 1000
        private const val RETRY_DELAY = 15L * 60 * 1000
        private val lock = Any()
    }
}

/** Restores inexact alarms after boot or a clock change, and delivers due reminders. */
class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val key = intent.data?.lastPathSegment
        val restore = action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED || action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!restore && (action != TaskReminders.ALARM || key == null)) return
        val pending = goAsync()
        executor.execute {
            try {
                val store = TaskReminders(context.applicationContext)
                runCatching { if (restore) store.restore() else store.deliver(requireNotNull(key)) }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    }
}
