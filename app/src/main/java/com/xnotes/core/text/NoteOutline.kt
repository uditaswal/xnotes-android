package com.xnotes.core.text

/** One heading of a typed note: the paragraph it is, how deep it nests (1 is the top) and its words. */
data class OutlineHeading(val paragraph: Int, val level: Int, val title: String)

/**
 * The table of contents of a typed note, read from its headings. Headings inside a table cell, empty
 * headings and rules are left out, and a title is one line however the heading was typed.
 */
object NoteOutline {
    fun of(paragraphs: List<Paragraph>): List<OutlineHeading> = buildList {
        for ((index, p) in paragraphs.withIndex()) {
            if (p.headingLevel <= 0 || p.table != null || p.rule) continue
            val title = p.plainText().replace(Regex("\\s+"), " ").trim()
            if (title.isNotEmpty()) add(OutlineHeading(index, p.headingLevel, title))
        }
    }
}
