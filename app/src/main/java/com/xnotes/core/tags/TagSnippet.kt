package com.xnotes.core.tags

/** A short excerpt around a tag, for the list of notes that carry it. */
object TagSnippet {
    /** About [width] characters of [text] around the first use of [tag] (or a tag nested under it); null when there is none. */
    fun around(text: String, tag: String, width: Int = 90): String? {
        val span = TagParser.inText(text).firstOrNull { TagTree.isWithin(it.name, tag) } ?: return null
        val lineStart = text.lastIndexOf('\n', span.range.first).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', span.range.last).let { if (it < 0) text.length else it }
        var from = lineStart
        var to = lineEnd
        if (to - from > width) {
            from = (span.range.first - width / 2).coerceAtLeast(lineStart)
            to = (from + width).coerceAtMost(lineEnd)
            from = (to - width).coerceAtLeast(lineStart)
        }
        val body = text.substring(from, to).trim()
        return (if (from > lineStart) "…" else "") + body + (if (to < lineEnd) "…" else "")
    }
}
