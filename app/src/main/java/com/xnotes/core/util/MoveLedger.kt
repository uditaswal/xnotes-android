package com.xnotes.core.util

/**
 * The files and folders moved or renamed in the last little while, so a save that was queued
 * before a move, or that is still aimed at the old address, lands at the new one. A folder's move
 * carries every document beneath it, as [DocKeys.moved] does.
 *
 * A move is only followed for [window] milliseconds: long enough for a queued save to catch up,
 * short enough that a new file later made at the old address is not sent after the old one.
 */
class MoveLedger(private val window: Long = 15_000L, private val limit: Int = 64) {

    private class Move(val oldUri: String, val newUri: String, val from: String, val to: String, val at: Long)

    private val moves = ArrayDeque<Move>()

    /** Record that the document at [oldUri] (key [from]) moved to [newUri] (key [to]) at [now]. */
    @Synchronized
    fun record(oldUri: String, newUri: String, from: String, to: String, now: Long) {
        if (oldUri == newUri && from == to) return
        moves.addLast(Move(oldUri, newUri, from, to, now))
        while (moves.size > limit) moves.removeFirst()
    }

    /**
     * Where [uri] is now, after every move recorded within the window, in order. [keyOf] gives a
     * uri's document key, and [rebuild] makes the uri of a document beneath a moved folder from
     * that document's new key, or null when it cannot.
     */
    @Synchronized
    fun follow(uri: String, now: Long, keyOf: (String) -> String, rebuild: (uri: String, key: String) -> String?): String {
        while (moves.isNotEmpty() && now - moves.first().at > window) moves.removeFirst()
        var at = uri
        for (m in moves) at = step(at, m.oldUri, m.newUri, m.from, m.to, keyOf, rebuild) ?: at
        return at
    }

    companion object {
        /**
         * Where [uri] went when the document at [oldUri] (key [from]) moved to [newUri] (key [to]):
         * [newUri] for that document itself, a rebuilt uri for one beneath it, and null when the
         * move did not touch [uri].
         */
        fun step(
            uri: String,
            oldUri: String,
            newUri: String,
            from: String,
            to: String,
            keyOf: (String) -> String,
            rebuild: (uri: String, key: String) -> String?,
        ): String? {
            if (uri == oldUri) return newUri
            val key = keyOf(uri)
            if (key == from) return newUri
            val moved = DocKeys.moved(key, from, to) ?: return null
            return rebuild(uri, moved)
        }
    }
}
