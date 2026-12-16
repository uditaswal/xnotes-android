package com.xnotes.core.tags

import com.xnotes.core.md.MarkdownSource

/**
 * Renames a tag inside one note's text. Renaming `court` to `matter` also turns `court/high` into
 * `matter/high`. Only the tag's own characters are replaced, so the text around them, code and anything the
 * parser ignores stay byte for byte as they were.
 */
object TagRename {
    /** The rewritten text, and how many tags in it changed. */
    class Result(val text: String, val count: Int)

    /** Renames in a Markdown note's [text]; null when the note holds no such tag. [to] must be a valid tag. */
    fun markdown(text: String, from: String, to: String): Result? = rewrite(text, TagParser.inMarkdown(MarkdownSource(text)), from, to)

    /** Renames in plain [text]; null when it holds no such tag. */
    fun plain(text: String, from: String, to: String): Result? = rewrite(text, TagParser.inText(text), from, to)

    /** How many tags in [text] a rename of [from] would change. */
    fun countIn(text: String, from: String): Int = TagParser.inMarkdown(MarkdownSource(text)).count { TagTree.isWithin(it.name, from) }

    private fun rewrite(text: String, spans: List<TagSpan>, from: String, to: String): Result? {
        val old = TagParser.normalize(from) ?: return null
        val new = TagParser.normalize(to) ?: return null
        if (old == new) return null
        val hits = spans.filter { TagTree.isWithin(it.name, old) }
        val depth = old.count { it == '/' }
        if (hits.isEmpty()) return null
        val out = StringBuilder(text.length + 16)
        var cursor = 0
        for (span in hits.sortedBy { it.range.first }) {
            if (span.range.first < cursor) continue
            out.append(text, cursor, span.range.first)
            out.append(new)
            // Keep the tail of a nested tag as it was written, so only the renamed part changes.
            // The end is found in the written text: its canonical form (NFC, lower case) can differ in length.
            out.append(text, prefixEnd(text, span.range, depth), span.range.last + 1)
            cursor = span.range.last + 1
        }
        out.append(text, cursor, text.length)
        return Result(out.toString(), hits.size)
    }

    /** Where the first [depth] + 1 levels of the tag written at [span] end: at its next `/`, or its end. */
    private fun prefixEnd(text: String, span: IntRange, depth: Int): Int {
        var seen = 0
        for (i in span) {
            if (text[i] != '/') continue
            if (seen == depth) return i
            seen++
        }
        return span.last + 1
    }
}
