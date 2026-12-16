package com.xnotes.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.xnotes.R

/**
 * Keeps the voice going while xnotes is off screen or the screen is off. Android stops an app
 * that is not in front unless a foreground service of type media playback runs, and that service
 * must show itself: the Reading aloud notification, with Back, Pause or Play, Forward and Stop. The
 * reading itself is [com.xnotes.ui.ReadAloud]'s; this only holds the process in front and relays
 * the buttons.
 */
class ReadAloudService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> com.xnotes.ui.ReadAloud.toggle()
            ACTION_BACK -> com.xnotes.ui.ReadAloud.back()
            ACTION_FORWARD -> com.xnotes.ui.ReadAloud.forward()
            ACTION_STOP -> com.xnotes.ui.ReadAloud.stop()
            else -> {
                starting = false
                // Started with startForegroundService, so it must go to the foreground even when the
                // reading already ended, or the system ends the app; it then stops at once.
                val state = com.xnotes.ui.ReadAloud.notice()
                val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
                try {
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, build(this, state ?: Notice("", "", false)), type)
                } catch (_: RuntimeException) {
                    com.xnotes.ui.ReadAloud.stop()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (state == null) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Swiped away from Recents: the reading ends with the task. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        com.xnotes.ui.ReadAloud.stop()
        stopSelf()
    }

    /** What the notification shows: the note, the sentence being read, and whether it is playing. */
    class Notice(val title: String, val sentence: String, val playing: Boolean)

    companion object {
        private const val CHANNEL = "read_aloud"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_TOGGLE = "com.xnotes.readaloud.TOGGLE"
        private const val ACTION_BACK = "com.xnotes.readaloud.BACK"
        private const val ACTION_FORWARD = "com.xnotes.readaloud.FORWARD"
        private const val ACTION_STOP = "com.xnotes.readaloud.STOP"

        /**
         * Set from [start] until the service's first [onStartCommand]. Stopping the service in that gap
         * would end a service told to go to the foreground before it could, which the system punishes
         * by ending the app; [stop] leaves it to go up and stop itself instead. Main thread only.
         */
        private var starting = false

        fun start(context: Context) {
            ensureChannel(context)
            starting = true
            try {
                ContextCompat.startForegroundService(context, Intent(context, ReadAloudService::class.java))
            } catch (e: RuntimeException) {
                starting = false
                throw e
            }
        }

        fun stop(context: Context) {
            if (starting) return // see [starting]: it finds no reading and stops itself
            context.stopService(Intent(context, ReadAloudService::class.java))
        }

        /** Show [state] in the notification the service already put up. */
        fun update(context: Context, state: Notice) {
            runCatching { context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(context, state)) }
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) != null) return
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.read_aloud_channel), NotificationManager.IMPORTANCE_LOW)
            channel.setShowBadge(false)
            nm.createNotificationChannel(channel)
        }

        private fun build(context: Context, state: Notice): Notification {
            // What a locked screen, or anything shown in its place, may see: never the note's words.
            val public = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_read)
                .setContentTitle(context.getString(R.string.read_aloud_notice_title))
                .setSilent(true)
                .setShowWhen(false)
                .build()
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
            fun action(name: String) = PendingIntent.getService(
                context, name.hashCode(), Intent(context, ReadAloudService::class.java).setAction(name),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_read)
                .setContentTitle(state.title.ifBlank { context.getString(R.string.read_aloud_notice_title) })
                .setContentText(state.sentence)
                .setStyle(NotificationCompat.BigTextStyle().bigText(state.sentence))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(open)
                .addAction(0, context.getString(R.string.read_aloud_back), action(ACTION_BACK))
                .addAction(
                    0,
                    context.getString(if (state.playing) R.string.read_aloud_pause else R.string.read_aloud_play),
                    action(ACTION_TOGGLE),
                )
                .addAction(0, context.getString(R.string.read_aloud_forward), action(ACTION_FORWARD))
                .addAction(0, context.getString(R.string.read_aloud_close), action(ACTION_STOP))
                .build()
        }
    }
}
