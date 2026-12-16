package com.xnotes.core.search

/**
 * Keeps a library search from being filled by a few notes. Hits arrive in display order; each note may
 * show at most [perNote] of them, and the list stops at [limit]. A common word in many passages of the
 * first notes then still leaves room for every other note that holds it.
 */
object SearchSpread {
    const val PER_NOTE = 3
    const val LIMIT = 150

    fun <T> spread(hits: Iterator<T>, note: (T) -> String, perNote: Int = PER_NOTE, limit: Int = LIMIT): List<T> {
        val out = ArrayList<T>()
        val shown = HashMap<String, Int>()
        while (out.size < limit && hits.hasNext()) {
            val hit = hits.next()
            val key = note(hit)
            val count = shown[key] ?: 0
            if (count >= perNote) continue
            shown[key] = count + 1
            out.add(hit)
        }
        return out
    }
}
