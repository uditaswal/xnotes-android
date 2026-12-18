package com.xnotes.platform

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import com.xnotes.core.search.ExtractedNote
import com.xnotes.core.search.NoteSearchQuery
import com.xnotes.core.search.NoteText
import com.xnotes.core.search.SearchSpread
import com.xnotes.core.sheet.CellAddress
import java.text.Normalizer

/** A marked excerpt and the position to open in the editor. */
internal data class SearchHit(
    val id: Long,
    val uri: String,
    val name: String,
    val title: String,
    val location: NoteText,
    val snippet: String,
) {
    val match: String
        get() = snippet.substringAfter(NoteSearchIndex.MATCH_START, "").substringBefore(NoteSearchIndex.MATCH_END)
}

/** A note carrying a tag, and an excerpt around where it is used (null for a tag only in frontmatter). */
internal data class TagNoteHit(val uri: String, val name: String, val title: String, val snippet: String?)

/** Reads tags out of the passages of notes that are not Markdown. */
internal object TagIndex {
    fun tagsOf(passages: List<NoteText>): Set<String> = passages.asSequence()
        .filter { it.target == NoteText.Target.FLOW || it.target == NoteText.Target.BOX || it.target == NoteText.Target.PAGE }
        .flatMapTo(LinkedHashSet()) { com.xnotes.core.tags.TagParser.namesIn(it.text) }
}

internal data class SearchFile(val uri: String, val name: String, val modified: Long, val size: Long)

/** A disposable, private index. The saved documents are the source of truth. */
internal class NoteSearchIndex(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "note_search.db", null, 4) {

    // Rows were deleted since the last merge, so their words may still sit in old segments.
    @Volatile private var scrubPending = false
    // Set by the upgrade that turned secure delete on: free pages from before may hold old text.
    @Volatile private var vacuumPending = false
    private var lastScrub = 0L

    override fun onConfigure(db: SQLiteDatabase) {
        // Deleted rows are overwritten with zeros, so a sealed or deleted note's text does not stay in free pages.
        db.rawQuery("PRAGMA secure_delete=ON", null).use { it.moveToFirst() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes(uri TEXT PRIMARY KEY, root TEXT NOT NULL, name TEXT NOT NULL, " +
            "title TEXT NOT NULL, modified INTEGER NOT NULL, size INTEGER NOT NULL, ink_pending INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX notes_root ON notes(root)")
        db.execSQL("CREATE TABLE locations(id INTEGER PRIMARY KEY, uri TEXT NOT NULL, page INTEGER NOT NULL, " +
            "target TEXT NOT NULL, paragraph INTEGER, char_start INTEGER NOT NULL, cell TEXT, ink INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX locations_uri ON locations(uri)")
        db.execSQL("CREATE VIRTUAL TABLE pages USING fts4(body, tokenize=unicode61)")
        db.execSQL("CREATE TABLE tags(uri TEXT NOT NULL, tag TEXT NOT NULL, ink INTEGER NOT NULL, PRIMARY KEY(uri, tag, ink))")
        db.execSQL("CREATE INDEX tags_tag ON tags(tag)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) vacuumPending = true
        db.execSQL("DROP TABLE IF EXISTS tags")
        db.execSQL("DROP TABLE IF EXISTS pages")
        db.execSQL("DROP TABLE IF EXISTS locations")
        db.execSQL("DROP TABLE IF EXISTS notes")
        onCreate(db)
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        onUpgrade(db, oldVersion, newVersion)

    fun isCurrent(root: String, file: SearchFile): Boolean = file.modified > 0 && readableDatabase.rawQuery(
        "SELECT 1 FROM notes WHERE uri=? AND root=? AND name=? AND modified=? AND size=?",
        arrayOf(file.uri, root, file.name, file.modified.toString(), file.size.toString()),
    ).use { it.moveToFirst() }

    fun put(root: String, file: SearchFile, note: ExtractedNote, inkPending: Boolean) = write { db ->
        deletePassages(db, file.uri)
        db.replaceOrThrow("notes", null, ContentValues().apply {
            put("uri", file.uri)
            put("root", root)
            put("name", file.name)
            put("title", note.title)
            put("modified", file.modified)
            put("size", file.size)
            put("ink_pending", if (inkPending) 1 else 0)
        })
        db.insertPassage(file.uri, NoteText(note.title, target = NoteText.Target.TITLE))
        note.passages.forEach { db.insertPassage(file.uri, it) }
        db.putTags(file.uri, note.tags ?: TagIndex.tagsOf(note.passages), ink = false)
    }

    fun pendingInk(root: String): List<SearchFile> = readableDatabase.rawQuery(
        "SELECT uri, name, modified, size FROM notes WHERE root=? AND ink_pending=1", arrayOf(root),
    ).use { rows ->
        buildList {
            while (rows.moveToNext()) add(SearchFile(rows.getString(0), rows.getString(1), rows.getLong(2), rows.getLong(3)))
        }
    }

    fun putInk(uri: String, passages: List<NoteText>) = write { db ->
        deletePassages(db, uri, inkOnly = true)
        passages.forEach { db.insertPassage(uri, it, ink = true) }
        db.delete("tags", "uri=? AND ink=1", arrayOf(uri))
        db.putTags(uri, TagIndex.tagsOf(passages), ink = true)
        db.execSQL("UPDATE notes SET ink_pending=0 WHERE uri=?", arrayOf(uri))
    }

    fun remove(uri: String) = write { remove(it, uri) }

    /** Removes all cached addresses for one provider document, even through a different tree grant. */
    fun removeAliases(uri: String) = write { db ->
        val key = PdfExports.keyOf(uri)
        val matches = db.rawQuery("SELECT uri FROM notes", null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val candidate = rows.getString(0)
                    if (PdfExports.keyOf(candidate) == key) add(candidate)
                }
            }
        }
        matches.forEach { remove(db, it) }
    }

    fun retainOnly(root: String, live: Set<String>) = write { db ->
        val stale = db.rawQuery("SELECT uri, root FROM notes", null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val uri = rows.getString(0)
                    if (rows.getString(1) != root || uri !in live) add(uri)
                }
            }
        }
        stale.forEach { remove(db, it) }
    }

    /** The address and file name of every indexed note under [root], for finding a note by its name. */
    fun names(root: String): List<Pair<String, String>> = readableDatabase.rawQuery(
        "SELECT uri, name FROM notes WHERE root=?", arrayOf(root),
    ).use { rows ->
        buildList { while (rows.moveToNext()) add(rows.getString(0) to rows.getString(1)) }
    }

    // No row limit in SQL: the rows stream from the cursor, and [SearchSpread] caps each note's passages
    // so a few early titles cannot fill the list.
    fun search(root: String, input: String, limit: Int = SearchSpread.LIMIT): List<SearchHit> {
        val match = NoteSearchQuery.toMatch(input) ?: return emptyList()
        return readableDatabase.rawQuery(
            "SELECT l.id, n.uri, n.name, n.title, l.page, l.target, l.paragraph, l.char_start, l.cell, " +
                "snippet(pages, '$MATCH_START', '$MATCH_END', '…', 0, 16) " +
                "FROM pages JOIN locations l ON l.id=pages.docid JOIN notes n ON n.uri=l.uri WHERE pages MATCH ? AND n.root=? " +
                "ORDER BY CASE l.target WHEN 'MARKDOWN' THEN 1 ELSE 0 END, n.title COLLATE NOCASE, l.page, l.id",
            arrayOf(match, root),
        ).use { rows ->
            val located = HashSet<String>()
            val hits = iterator {
                while (rows.moveToNext()) {
                    val uri = rows.getString(1)
                    val target = NoteText.Target.valueOf(rows.getString(5))
                    if (target == NoteText.Target.MARKDOWN && uri in located) continue
                    if (target != NoteText.Target.TITLE) located.add(uri)
                    val location = NoteText(
                        "", rows.getInt(4), target, if (rows.isNull(6)) null else rows.getInt(6),
                        rows.getInt(7), rows.getString(8)?.let { CellAddress.parse(it) },
                    )
                    yield(SearchHit(rows.getLong(0), uri, rows.getString(2), rows.getString(3), location, rows.getString(9)))
                }
            }
            SearchSpread.spread(hits, { it.uri }, limit = limit)
        }
    }

    /** Every (tag, note address) pair under [root], for the drawer's tag tree. */
    fun tagPairs(root: String): List<Pair<String, String>> = readableDatabase.rawQuery(
        "SELECT t.tag, t.uri FROM tags t JOIN notes n ON n.uri=t.uri WHERE n.root=?", arrayOf(root),
    ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0) to rows.getString(1)) } }

    /** The notes under [root] that carry [tag] or a tag nested under it, with an excerpt around its first use. */
    fun tagNotes(root: String, tag: String): List<TagNoteHit> {
        val notes = readableDatabase.rawQuery(
            "SELECT DISTINCT n.uri, n.name, n.title FROM tags t JOIN notes n ON n.uri=t.uri " +
                "WHERE n.root=? AND (t.tag=? OR t.tag LIKE ? ESCAPE '\\') ORDER BY n.title COLLATE NOCASE",
            arrayOf(root, tag, tag.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "/%"),
        ).use { rows -> buildList { while (rows.moveToNext()) add(Triple(rows.getString(0), rows.getString(1), rows.getString(2))) } }
        return notes.map { (uri, name, title) -> TagNoteHit(uri, name, title, snippetFor(uri, tag)) }
    }

    private fun snippetFor(uri: String, tag: String): String? = readableDatabase.rawQuery(
        "SELECT p.body FROM pages p JOIN locations l ON l.id=p.docid WHERE l.uri=? AND l.target<>'TITLE' AND l.target<>'PDF' " +
            "ORDER BY CASE l.target WHEN 'MARKDOWN' THEN 1 ELSE 0 END, l.page, l.id",
        arrayOf(uri),
    ).use { rows ->
        var found: String? = null
        while (found == null && rows.moveToNext()) found = com.xnotes.core.tags.TagSnippet.around(rows.getString(0), tag)
        found
    }

    private fun SQLiteDatabase.putTags(uri: String, tags: Set<String>, ink: Boolean) {
        for (tag in tags) insertWithOnConflict("tags", null, ContentValues().apply {
            put("uri", uri)
            put("tag", tag)
            put("ink", if (ink) 1 else 0)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    private fun remove(db: SQLiteDatabase, uri: String) {
        if (db.delete("tags", "uri=?", arrayOf(uri)) > 0) scrubPending = true
        deletePassages(db, uri)
        if (db.delete("notes", "uri=?", arrayOf(uri)) > 0) scrubPending = true
    }

    private fun deletePassages(db: SQLiteDatabase, uri: String, inkOnly: Boolean = false) {
        val where = if (inkOnly) "uri=? AND ink=1" else "uri=?"
        val args = arrayOf(uri)
        db.delete("pages", "docid IN (SELECT id FROM locations WHERE $where)", args)
        if (db.delete("locations", where, args) > 0) scrubPending = true
    }

    /**
     * Merges the full-text segments so deleted text is dropped, not only marked deleted.
     *
     * FTS4 keeps a deleted row's words in its old segments until they merge. With secure delete
     * on, the merged-away pages are zeroed. [now] is false after ordinary saves, which then merge
     * at most every [SCRUB_INTERVAL_MS]; a seal, a removal or a library scan merges at once.
     * Not on the UI thread.
     */
    fun scrub(now: Boolean, force: Boolean = false) {
        if (!force && !scrubPending && !vacuumPending) return
        val time = SystemClock.elapsedRealtime()
        if (!now && !vacuumPending && time - lastScrub < SCRUB_INTERVAL_MS) return
        lastScrub = time
        val db = writableDatabase
        db.execSQL("INSERT INTO pages(pages) VALUES('optimize')")
        scrubPending = false
        if (vacuumPending) {
            db.execSQL("VACUUM")
            vacuumPending = false
        }
    }

    private fun write(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun SQLiteDatabase.insertPassage(uri: String, passage: NoteText, ink: Boolean = false) {
        if (passage.text.isBlank()) return
        val body = Normalizer.normalize(passage.text, Normalizer.Form.NFC)
            .replace(MATCH_START, "").replace(MATCH_END, "")
        val id = insertOrThrow("locations", null, ContentValues().apply {
            put("uri", uri)
            put("page", passage.page)
            put("target", passage.target.name)
            put("paragraph", passage.paragraph)
            put("char_start", passage.start)
            put("cell", passage.cell?.toString())
            put("ink", if (ink) 1 else 0)
        })
        insertOrThrow("pages", null, ContentValues().apply {
            put("docid", id)
            put("body", body)
        })
    }

    companion object {
        const val MATCH_START = "\u0001"
        const val MATCH_END = "\u0002"
        private const val SCRUB_INTERVAL_MS = 10 * 60 * 1000L
    }
}
