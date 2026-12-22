package com.xnotes.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.calendar.DailyNames
import com.xnotes.core.calendar.DailyDefaults
import com.xnotes.core.calendar.DailyHours
import com.xnotes.core.calendar.DailyHoursPlan
import com.xnotes.core.calendar.DailyHoursMarkdown
import java.time.DayOfWeek
import com.xnotes.platform.MarkdownNoteStore
import java.time.LocalDate
import java.time.LocalTime

/**
 * Where daily notes live and what they start from. Kept in the app's own preferences, apart from
 * the shared settings file, so the Today button needs nothing else to work.
 */
internal class DailySettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("daily_notes", Context.MODE_PRIVATE)

    /** The folder under the notes folder, such as `Daily`; empty means the notes folder itself. */
    var folder: String
        get() = prefs.getString("folder", DailyNames.DEFAULT_FOLDER) ?: DailyNames.DEFAULT_FOLDER
        set(value) = prefs.edit().putString("folder", value.trim()).apply()

    /** The current defaults and date overrides. Existing notes keep their own hours. */
    fun hoursPlan(): DailyHoursPlan {
        val weekdays = mutableMapOf<DayOfWeek, DailyHours>()
        val dates = mutableMapOf<LocalDate, DailyHours>()
        for ((key, value) in prefs.all) {
            val hours = DailyHours.parse(value as? String) ?: continue
            when {
                key.startsWith("hours.weekday.") -> key.substringAfterLast('.').toIntOrNull()
                    ?.takeIf { it in 1..7 }?.let { weekdays[DayOfWeek.of(it)] = hours }
                key.startsWith("hours.date.") -> runCatching { LocalDate.parse(key.removePrefix("hours.date.")) }
                    .getOrNull()?.let { dates[it] = hours }
            }
        }
        return DailyHoursPlan(DailyHours.parse(prefs.getString("hours.default", null)) ?: DailyHours(), weekdays, dates)
    }

    fun setDefaultHours(hours: DailyHours) = prefs.edit().putString("hours.default", hours.encode()).apply()

    fun setWeekdayHours(day: DayOfWeek, hours: DailyHours?) =
        prefs.edit().putString("hours.weekday.${day.value}", hours?.encode()).apply()

    fun setDateHours(date: LocalDate, hours: DailyHours?) =
        prefs.edit().putString("hours.date.$date", hours?.encode()).apply()

    /** Reset daily defaults while preserving date-specific schedules. */
    fun resetDefaults() {
        val edit = prefs.edit()
        DailyDefaults.keysToReset(prefs.all.keys).forEach { edit.remove(it) }
        edit.apply()
    }

    /** The file under `assets/md_templates` a new day starts from; empty means a blank note. */
    var template: String
        get() = prefs.getString("template", DailyNames.DEFAULT_TEMPLATE) ?: DailyNames.DEFAULT_TEMPLATE
        set(value) = prefs.edit().putString("template", value).apply()
}

/** Finds or makes the daily note of a day. */
internal object DailyStore {
    private val lock = Any()

    /**
     * The address of `Daily/<date>.md`, made from the chosen template when it is not there yet.
     * The look-up and the creation share one lock, so two quick taps on Today give one note.
     * Null when the file could not be made. IO: call off the main thread.
     */
    fun openOrCreate(editor: Editor, root: String, date: LocalDate): String? = synchronized(lock) {
        val settings = DailySettings(editor.appContext)
        var parent = editor.browseRootDocId(root)
        for (part in DailyNames.folderParts(settings.folder)) parent = childFolder(editor, root, parent, part) ?: return null
        val name = DailyNames.fileName(date)
        editor.browseChildren(root, parent).firstOrNull { !it.isDir && it.name.equals(name, ignoreCase = true) }
            ?.let { return it.documentUri }
        val text = startingText(editor, settings, date)
        val made = editor.createNoteFile(root, parent, name, MarkdownNoteStore.MIME) { it.write(text.toByteArray(Charsets.UTF_8)) }
        if (made != null) editor.invalidateExplorerTree()
        made
    }

    private fun startingText(editor: Editor, settings: DailySettings, date: LocalDate): String {
        val template = settings.template
        if (template.isEmpty()) return ""
        return runCatching {
            val text = readMarkdownTemplate(editor.appContext.assets, template, date.atTime(LocalTime.now()))
            if (template == DailyNames.DEFAULT_TEMPLATE) DailyHoursMarkdown.fill(text, settings.hoursPlan().forDate(date))
            else text
        }.getOrDefault("")
    }

    /** The document id of the folder [name] under [parent], made when missing. */
    private fun childFolder(editor: Editor, root: String, parent: String, name: String): String? {
        editor.browseChildren(root, parent).firstOrNull { it.isDir && it.name.equals(name, ignoreCase = true) }
            ?.let { return editor.browseDocId(it.documentUri) }
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(root), parent)
        val made = runCatching {
            DocumentsContract.createDocument(editor.appContext.contentResolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
        }.getOrNull() ?: return null
        return runCatching { DocumentsContract.getDocumentId(made) }.getOrNull()
    }
}
