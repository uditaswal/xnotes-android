package com.xnotes.platform

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.xnotes.core.search.NoteSearchQuery

/** One search hit: the note, which page of it matched, and a short excerpt with the match marked. */
data class SearchHit(val uri: String, val title: String, val page: Int, val snippet: String)

/**
 * A full-text index of every note, kept in the app's private storage (never in the synced folder).
 *
 * Built lazily: a note is read and indexed only when its modified time differs from the stamp held
 * here, so a first index is one pass and later ones touch just what changed. Text comes from typed
 * notes, PDF text, and the OCR sidecars of scanned PDFs. Locked notes are never indexed, so their
 * words never reach a plain database. Android's bundled SQLite FTS4 does the matching.
 */
class NoteSearchIndex(context: Context) : SQLiteOpenHelper(context.applicationContext, "note_search.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes(uri TEXT PRIMARY KEY, title TEXT NOT NULL, modified INTEGER NOT NULL)")
        db.execSQL("CREATE VIRTUAL TABLE pages USING fts4(uri, page, body, tokenize=unicode61)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    /** True when [uri] is already indexed at [modified], so the caller can skip reading it. */
    fun isCurrent(uri: String, modified: Long): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM notes WHERE uri=? AND modified=?", arrayOf(uri, modified.toString()),
    ).use { it.moveToFirst() }

    /** Replace everything indexed for [uri] with [pageTexts], one string per page. */
    fun put(uri: String, title: String, modified: Long, pageTexts: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("pages", "uri=?", arrayOf(uri))
            db.replace("notes", null, ContentValues().apply { put("uri", uri); put("title", title); put("modified", modified) })
            pageTexts.forEachIndexed { i, text ->
                if (text.isNotBlank()) db.insert("pages", null, ContentValues().apply { put("uri", uri); put("page", i); put("body", text) })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Drop notes that are no longer in the folder. */
    fun retainOnly(live: Set<String>) {
        val db = writableDatabase
        val stale = db.rawQuery("SELECT uri FROM notes", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        for (uri in stale) if (uri !in live) {
            db.delete("notes", "uri=?", arrayOf(uri))
            db.delete("pages", "uri=?", arrayOf(uri))
        }
    }

    fun search(input: String, limit: Int = 50): List<SearchHit> {
        val match = NoteSearchQuery.toMatch(input) ?: return emptyList()
        return readableDatabase.rawQuery(
            "SELECT p.uri, n.title, p.page, snippet(pages, '[', ']', '…', 2, 12) " +
                "FROM pages p JOIN notes n ON n.uri = p.uri WHERE pages MATCH ? LIMIT ?",
            arrayOf(match, limit.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(SearchHit(c.getString(0), c.getString(1), c.getInt(2), c.getString(3))) } }
    }
}
