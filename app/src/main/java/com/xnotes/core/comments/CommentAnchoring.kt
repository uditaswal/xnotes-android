package com.xnotes.core.comments

/** Where a comment sits in typed text: the quoted words and a little of what surrounds them. */
data class TextAnchor(val quote: String, val before: String, val after: String, val offset: Int)

/**
 * Pins comments on typed notes to their words rather than to character positions, so a comment
 * follows its quote when text is typed before it. Used for the sidecar file beside a Markdown note.
 */
object CommentAnchoring {
    const val CONTEXT = 32

    /** The anchor for [start] until [end] of [text]. */
    fun anchorFor(text: String, start: Int, end: Int): TextAnchor {
        val s = start.coerceIn(0, text.length)
        val e = end.coerceIn(s, text.length)
        return TextAnchor(
            text.substring(s, e),
            text.substring((s - CONTEXT).coerceAtLeast(0), s),
            text.substring(e, (e + CONTEXT).coerceAtMost(text.length)),
            s,
        )
    }

    /**
     * Where the quote now starts in [text], or null when it is gone. Every occurrence is scored by
     * how much of the saved context still surrounds it, with the old offset breaking ties.
     */
    fun locate(text: String, anchor: TextAnchor): Int? {
        val quote = anchor.quote
        if (quote.isEmpty()) return anchor.offset.coerceIn(0, text.length).takeIf { anchor.offset <= text.length }
        var best = -1
        var bestScore = -1
        var bestDistance = Int.MAX_VALUE
        var from = text.indexOf(quote)
        while (from >= 0) {
            val score = commonSuffix(text.substring(0, from), anchor.before) +
                commonPrefix(text.substring(from + quote.length), anchor.after)
            val distance = kotlin.math.abs(from - anchor.offset)
            if (score > bestScore || (score == bestScore && distance < bestDistance)) {
                best = from; bestScore = score; bestDistance = distance
            }
            from = text.indexOf(quote, from + 1)
        }
        return best.takeIf { it >= 0 }
    }

    /** The anchor refreshed against [text] after an edit, or null when the quote was lost. */
    fun reanchor(text: String, anchor: TextAnchor): TextAnchor? {
        val at = locate(text, anchor) ?: return null
        return anchorFor(text, at, at + anchor.quote.length)
    }

    private fun commonPrefix(a: String, b: String): Int {
        val n = minOf(a.length, b.length)
        var i = 0
        while (i < n && a[i] == b[i]) i++
        return i
    }

    private fun commonSuffix(a: String, b: String): Int {
        val n = minOf(a.length, b.length)
        var i = 0
        while (i < n && a[a.length - 1 - i] == b[b.length - 1 - i]) i++
        return i
    }
}
