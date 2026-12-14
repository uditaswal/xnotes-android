package com.xnotes.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.calendar.DailyNames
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
     * Null when no notes folder is chosen or the file could not be made. IO: call off the main thread.
     */
    fun openOrCreate(editor: Editor, date: LocalDate): String? = synchronized(lock) {
        val root = editor.browseRoot ?: return null
        val settings = DailySettings(editor.appContext)
        var parent = editor.browseRootDocId(root)
        for (part in DailyNames.folderParts(settings.folder)) parent = childFolder(editor, root, parent, part) ?: return null
        val name = DailyNames.fileName(date)
        editor.browseChildren(root, parent).firstOrNull { !it.isDir && it.name.equals(name, ignoreCase = true) }
            ?.let { return it.documentUri }
        val text = startingText(editor, settings.template, date)
        val made = editor.createNoteFile(root, parent, name, MarkdownNoteStore.MIME) { it.write(text.toByteArray(Charsets.UTF_8)) }
        if (made != null) editor.invalidateExplorerTree()
        made
    }

    private fun startingText(editor: Editor, template: String, date: LocalDate): String {
        if (template.isEmpty()) return ""
        return runCatching {
            readMarkdownTemplate(editor.appContext.assets, template, date.atTime(LocalTime.now()))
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
