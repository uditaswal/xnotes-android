package com.xnotes.platform

import android.content.Context
import android.net.Uri

/**
 * Brings the [NoteSearchIndex] up to date with the notes folder.
 *
 * Lists the tree once, skips every note whose modified time already matches the index, and reads
 * only the rest. Locked notes are recognised by their magic bytes and left out, so ciphertext and
 * private words never reach the plain database. Run it off the main thread, when the search panel
 * opens, never in the background.
 */
object NoteSearchIndexer {
    private const val LOCK_MAGIC = "XNLOCK"

    /** Index [root]; returns how many notes were read this time. */
    fun refresh(context: Context, root: String, index: NoteSearchIndex, isCancelled: () -> Boolean = { false }): Int {
        val source = TaskFolderSource(context.contentResolver, Uri.parse(root))
        val live = HashSet<String>()
        var read = 0
        for (note in source.notes()) {
            if (isCancelled()) return read
            live.add(note.uri)
            if (index.isCurrent(note.uri, note.modified)) continue
            val text = source.read(note)
            if (text == null || text.startsWith(LOCK_MAGIC)) {
                index.put(note.uri, note.name.substringBeforeLast('.'), note.modified, emptyList())
            } else {
                index.put(note.uri, note.name.substringBeforeLast('.'), note.modified, listOf(text))
            }
            read++
        }
        if (!isCancelled()) index.retainOnly(live)
        return read
    }
}
