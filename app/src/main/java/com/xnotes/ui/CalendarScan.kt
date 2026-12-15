package com.xnotes.ui

import android.net.Uri
import com.xnotes.core.calendar.CalendarEntry
import com.xnotes.core.calendar.DateGather
import com.xnotes.platform.TaskFolderSource
import com.xnotes.platform.VaultFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reads the notes folder once, on demand, for everything with a date. Nothing is kept or indexed. */
internal object CalendarScan {
    private const val MAX_NOTES = 3000

    /** Every dated entry under [root]; stops early when the caller's coroutine is cancelled. */
    suspend fun scan(editor: Editor, root: String): List<CalendarEntry> = withContext(Dispatchers.IO) {
        val resolver = editor.appContext.contentResolver
        val source = TaskFolderSource(resolver, Uri.parse(root))
        val out = ArrayList<CalendarEntry>()
        for (note in source.notes().take(MAX_NOTES)) {
            currentCoroutineContext().ensureActive()
            if (VaultFiles.isSealed(resolver, note.uri) != false) continue
            out += DateGather.fromNote(note.uri, note.name, source.read(note))
        }
        out
    }
}
