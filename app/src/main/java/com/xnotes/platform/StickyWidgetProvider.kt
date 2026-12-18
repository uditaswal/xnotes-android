package com.xnotes.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.RemoteViews
import com.xnotes.EditorActivity
import com.xnotes.R
import com.xnotes.core.model.StickyColor
import com.xnotes.core.model.StickyItem
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal data class StickyWidgetLink(val uri: String, val stickyId: String? = null, val page: Int? = null)

open class StickyWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                synchronized(pinLock) {
                    val prefs = store(context)
                    val pinned = prefs.getString(PIN_URI, null)
                    if (pinned != null && !canSnapshot(context, Uri.parse(pinned))) clearPin(prefs)
                    manager.updateAppWidget(ids, views(context))
                }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == UNPIN) {
            synchronized(pinLock) {
                clearPin(store(context))
                refresh(context)
            }
        } else {
            super.onReceive(context, intent)
        }
    }

    companion object {
        private const val OPEN = "com.xnotes.widget.OPEN_STICKY"
        private const val UNPIN = "com.xnotes.widget.UNPIN_STICKY"
        private const val TOKEN = "token"
        private const val PIN_URI = "pin_uri"
        private const val PIN_ID = "pin_id"
        private const val PIN_PAGE = "pin_page"
        private const val PIN_TEXT = "pin_text"
        private const val PIN_COLOR = "pin_color"
        private const val QUICK_URI = "quick_uri"
        private const val QUICK_TOKEN = "quick_token"
        private const val SHARED_URI = "shared_uri"
        private const val SHARED_TOKEN = "shared_token"
        private val pinLock = Any()
        private val blockedPins = HashSet<String>()

        private fun store(context: Context): SharedPreferences = context.getSharedPreferences("sticky_widget", Context.MODE_PRIVATE)

        internal fun pin(context: Context, link: StickyWidgetLink, note: StickyItem): Boolean = synchronized(pinLock) {
            if (widgetIds(context).isEmpty()) return false
            val uri = Uri.parse(link.uri)
            if (PdfExports.keyOf(link.uri) in blockedPins) return false
            if (uri.scheme != "content" || !canSnapshot(context, uri)) return false
            val content = note.content
            store(context).edit()
                .putString(TOKEN, UUID.randomUUID().toString())
                .putString(PIN_URI, link.uri)
                .putString(PIN_ID, note.id)
                .putInt(PIN_PAGE, link.page ?: -1)
                .putString(PIN_TEXT, content.text.take(320))
                .putString(PIN_COLOR, content.color.id)
                .apply()
            refresh(context)
            true
        }

        private fun canSnapshot(context: Context, uri: Uri): Boolean = runCatching {
            if (VaultFiles.isSealed(context.contentResolver, uri.toString()) != false) return false
            val tree = VaultFiles.treeOf(uri) ?: return true
            VaultFiles.ancestors(context, tree, uri).none { VaultFiles.folderIsLocked(context, tree, it) }
        }.getOrDefault(false)

        /** Blocks new pins and durably removes any existing snapshot before sealing a PDF. */
        internal fun <T> withoutPdfPin(context: Context, uri: String, write: () -> T): T {
            val key = PdfExports.keyOf(uri)
            synchronized(pinLock) {
                check(blockedPins.add(key)) { "The PDF is already being protected." }
                try {
                    val prefs = store(context)
                    val pinned = prefs.getString(PIN_URI, null)
                    if (pinned != null && PdfExports.keyOf(pinned) == key) {
                        check(prefs.edit().remove(TOKEN).remove(PIN_URI).remove(PIN_ID).remove(PIN_PAGE)
                            .remove(PIN_TEXT).remove(PIN_COLOR).commit()
                        ) { "The private widget snapshot could not be removed." }
                        runCatching { refresh(context) }
                    }
                } catch (failure: Throwable) {
                    blockedPins.remove(key)
                    throw failure
                }
            }
            try {
                return write()
            } finally {
                synchronized(pinLock) { blockedPins.remove(key) }
            }
        }

        /** Remove the persistent snapshot as soon as a note is sealed locally. */
        internal fun forgetPin(context: Context, uri: String) {
            synchronized(pinLock) {
                val prefs = store(context)
                val pinned = prefs.getString(PIN_URI, null) ?: return
                if (PdfExports.keyOf(pinned) != PdfExports.keyOf(uri)) return
                clearPin(prefs)
                runCatching { refresh(context) }
            }
        }

        private fun clearPin(prefs: SharedPreferences) {
            prefs.edit().remove(TOKEN).remove(PIN_URI).remove(PIN_ID).remove(PIN_PAGE)
                .remove(PIN_TEXT).remove(PIN_COLOR).apply()
        }

        /** The note the pinned sticky widget shows, if any: a cheap test before [sync] does any work. */
        internal fun pinnedUri(context: Context): String? = store(context).getString(PIN_URI, null)

        /** The pinned note's file moved: [follow] gives its new address, or null when the move left it alone. */
        internal fun moved(context: Context, follow: (String) -> String?) {
            synchronized(pinLock) {
                val prefs = store(context)
                val uri = prefs.getString(PIN_URI, null) ?: return
                val moved = follow(uri)?.takeIf { it != uri } ?: return
                prefs.edit().putString(PIN_URI, moved).apply()
            }
        }

        /** Update the launcher snapshot when an open document edits or removes its pinned note. */
        internal fun sync(context: Context, uri: String?, allowed: Boolean, find: (String) -> Pair<Int?, StickyItem>?) {
            if (uri == null) return
            synchronized(pinLock) {
                val prefs = store(context)
                if (prefs.getString(PIN_URI, null) != uri) return
                val id = prefs.getString(PIN_ID, null) ?: return
                val pin = if (allowed) find(id) else null
                if (pin == null) {
                    clearPin(prefs)
                } else {
                    val (page, item) = pin
                    val text = item.content.text.take(320)
                    val color = item.content.color.id
                    if (prefs.getString(PIN_TEXT, null) == text && prefs.getString(PIN_COLOR, null) == color &&
                        prefs.getInt(PIN_PAGE, -1) == (page ?: -1)
                    ) return
                    prefs.edit().putInt(PIN_PAGE, page ?: -1).putString(PIN_TEXT, text).putString(PIN_COLOR, color).apply()
                }
                refresh(context)
            }
        }

        /** Resolve only tokens issued to our launcher or capture activity. */
        internal fun link(context: Context, intent: Intent): StickyWidgetLink? {
            if (intent.action != OPEN) return null
            val token = intent.getStringExtra(TOKEN) ?: return null
            val prefs = store(context)
            return when (token) {
                prefs.getString(TOKEN, null) -> prefs.getString(PIN_URI, null)?.let { uri ->
                    StickyWidgetLink(uri, prefs.getString(PIN_ID, null), prefs.getInt(PIN_PAGE, -1).takeIf { it >= 0 })
                }
                prefs.getString(QUICK_TOKEN, null) -> prefs.getString(QUICK_URI, null)?.let { StickyWidgetLink(it) }
                prefs.getString(SHARED_TOKEN, null) -> prefs.getString(SHARED_URI, null)?.let { StickyWidgetLink(it) }
                else -> null
            }
        }

        internal fun quickSaved(context: Context, uri: Uri): Intent = synchronized(pinLock) {
            val token = UUID.randomUUID().toString()
            store(context).edit().putString(QUICK_TOKEN, token).putString(QUICK_URI, uri.toString()).apply()
            refresh(context)
            openIntent(context, token)
        }

        /**
         * The one-time link the share sheet opens its saved file through. It has a slot of its own, so
         * a share never takes over the widget's quick-open pad and the widget is left as it was.
         */
        internal fun shareSaved(context: Context, uri: Uri): Intent = synchronized(pinLock) {
            val token = UUID.randomUUID().toString()
            store(context).edit().putString(SHARED_TOKEN, token).putString(SHARED_URI, uri.toString()).apply()
            openIntent(context, token)
        }

        private fun widgetIds(context: Context): IntArray {
            val manager = AppWidgetManager.getInstance(context)
            return manager.getAppWidgetIds(ComponentName(context, StickyWidgetProvider::class.java)) +
                manager.getAppWidgetIds(ComponentName(context, StickyWidgetWideProvider::class.java))
        }

        private fun refresh(context: Context) {
            val ids = widgetIds(context)
            if (ids.isNotEmpty()) AppWidgetManager.getInstance(context).updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val prefs = store(context)
            val pinned = prefs.getString(PIN_URI, null) != null
            val token = prefs.getString(if (pinned) TOKEN else QUICK_TOKEN, null)
            val paper = StickyColor.fromId(prefs.getString(PIN_COLOR, null)).paper
            val capture = PendingIntent.getActivity(context, 0, Intent(context, StickyWidgetCaptureActivity::class.java), pendingFlags)
            val open = token?.let { PendingIntent.getActivity(context, 1, openIntent(context, it), pendingFlags) } ?: capture
            val unpin = PendingIntent.getBroadcast(context, 2, Intent(context, StickyWidgetProvider::class.java).setAction(UNPIN), pendingFlags)
            return RemoteViews(context.packageName, R.layout.sticky_widget).apply {
                setTextViewText(R.id.sticky_widget_heading, context.getString(if (pinned) R.string.sticky_note_add else R.string.sticky_widget_quick))
                val body = if (pinned) prefs.getString(PIN_TEXT, "").orEmpty().ifBlank { context.getString(R.string.sticky_text_hint) }
                else context.getString(if (token != null) R.string.sticky_widget_open else R.string.sticky_text_hint)
                setTextViewText(R.id.sticky_widget_text, body)
                setInt(R.id.sticky_widget_color, "setBackgroundColor", paper.toArgb())
                setViewVisibility(R.id.sticky_widget_clear, if (pinned) android.view.View.VISIBLE else android.view.View.GONE)
                setOnClickPendingIntent(R.id.sticky_widget_body, open)
                setOnClickPendingIntent(R.id.sticky_widget_capture, capture)
                setOnClickPendingIntent(R.id.sticky_widget_clear, unpin)
            }
        }

        private val pendingFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        private fun openIntent(context: Context, token: String) =
            Intent(context, EditorActivity::class.java).setAction(OPEN).putExtra(TOKEN, token)
    }
}

/** The same widget with a four-column default in the launcher picker. */
class StickyWidgetWideProvider : StickyWidgetProvider()
