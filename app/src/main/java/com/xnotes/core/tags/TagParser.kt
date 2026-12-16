package com.xnotes.core.tags

import com.xnotes.core.md.MarkdownSource
import java.text.Normalizer
import java.util.Locale

/**
 * One tag found in a text. [name] is the canonical form (no `#`, lower case, composed); [range] covers the
 * tag as written, without the `#`, so a rename can replace exactly those characters.
 */
data class TagSpan(val name: String, val range: IntRange, val frontmatter: Boolean = false)

/**
 * Finds tags: `#tag` and `#nested/tag` in text, and the `tags:` list in a note's frontmatter. A `#` only
 * starts a tag at the start of a line or after a space or an opening bracket or quote, so web addresses,
 * link targets, `[[Note#Heading]]` and words like `C#` are left alone. Code (fenced, and inline between
 * backticks), headings, links, addresses and HTML tags are skipped. A tag holds letters of any script,
 * digits, `_`, `-` and `/`, and has at least one letter, so `#1` is not a tag.
 */
object TagParser {
    /** The canonical form of a tag as typed (with or without `#`), or null when it is not a valid tag. */
    fun normalize(input: String): String? {
        val raw = input.trim().removePrefix("#")
        if (raw.isEmpty() || raw.any { !isTagChar(it) }) return null
        val end = tagEnd(raw, 0)
        if (end != raw.length) return null
        return canonical(raw)
    }

    /** Every tag in a Markdown note's [source], frontmatter included, with offsets into `source.text`. */
    fun inMarkdown(source: MarkdownSource): List<TagSpan> {
        val full = source.text
        val bodyStart = (full.length - source.body.length).coerceAtLeast(0)
        return frontmatterTags(full, 0, bodyStart) + inText(full, bodyStart)
    }

    /** Every tag in plain or Markdown [text] from [from] on, with offsets into [text]. */
    fun inText(text: String, from: Int = 0): List<TagSpan> {
        val found = ArrayList<TagSpan>()
        var fence: Pair<Char, Int>? = null
        var lineStart = from
        // Indented code: four spaces (or a tab) after a blank line, outside a list item, until a line that is not.
        var prevBlank = true
        var inList = false
        var indentedCode = false
        while (lineStart < text.length) {
            var lineEnd = text.indexOf('\n', lineStart)
            val next = if (lineEnd < 0) text.length.also { lineEnd = it } else lineEnd + 1
            val open = fence
            val blank = open == null && text.substring(lineStart, lineEnd).isBlank()
            val indented = open == null && !blank && indentOf(text, lineStart, lineEnd) >= 4
            if (open == null && !blank) {
                indentedCode = indented && (indentedCode || (prevBlank && !inList))
                if (!indented) inList = isListItem(text, lineStart, lineEnd)
            }
            val mark = if (indentedCode) null else fenceMark(text, lineStart, lineEnd)
            when {
                open != null -> if (mark != null && mark.first == open.first && mark.second >= open.second && fenceIsBare(text, lineStart, lineEnd)) fence = null
                indentedCode || blank -> Unit
                mark != null -> fence = mark
                isHeading(text, lineStart, lineEnd) -> Unit
                else -> scanLine(text, lineStart, lineEnd, found)
            }
            if (open == null) prevBlank = blank
            lineStart = next
        }
        return found
    }

    /** The width of the line's leading spaces, a tab counting as four. */
    private fun indentOf(text: String, start: Int, end: Int): Int {
        var width = 0
        for (i in start until end) {
            when (text[i]) {
                ' ' -> width++
                '\t' -> width += 4 - width % 4
                else -> return width
            }
        }
        return width
    }

    /** Whether the line starts a list item: `-`, `*`, `+` or `1.` / `1)` and a space, after at most three spaces. */
    private fun isListItem(text: String, start: Int, end: Int): Boolean {
        var i = start
        while (i < end && i - start < 3 && text[i] == ' ') i++
        if (i < end && text[i] in "-*+") return i + 1 >= end || text[i + 1] == ' ' || text[i + 1] == '\t'
        val digits = i
        while (i < end && i - digits < 9 && text[i].isDigit()) i++
        if (i == digits || i >= end || text[i] !in ".)") return false
        return i + 1 >= end || text[i + 1] == ' ' || text[i + 1] == '\t'
    }

    /** The distinct canonical tags in a Markdown note. */
    fun namesIn(source: MarkdownSource): Set<String> = inMarkdown(source).mapTo(LinkedHashSet()) { it.name }

    /** The distinct canonical tags in plain [text]. */
    fun namesIn(text: String): Set<String> = inText(text).mapTo(LinkedHashSet()) { it.name }

    internal fun canonical(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFC).lowercase(Locale.ROOT)

    internal fun isTagChar(c: Char): Boolean =
        c == '_' || c == '-' || c == '/' || Character.isLetterOrDigit(c) || Character.getType(c).let {
            it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt()
        }

    /** The end (exclusive) of a valid tag starting at [start], or [start] when there is none. */
    internal fun tagEnd(text: String, start: Int): Int {
        var i = start
        while (i < text.length && isTagChar(text[i])) {
            // An empty nested part ("a//b") ends the tag before the second slash.
            if (text[i] == '/' && (i == start || text[i - 1] == '/')) break
            i++
        }
        while (i > start && (text[i - 1] == '/' || text[i - 1] == '-')) i--
        if (i == start) return start
        var letter = false
        for (k in start until i) if (Character.isLetter(text[k])) { letter = true; break }
        return if (letter) i else start
    }

    private fun fenceMark(text: String, start: Int, end: Int): Pair<Char, Int>? {
        var i = start
        while (i < end && i - start < 3 && text[i] == ' ') i++
        val c = text.getOrNull(i)?.takeIf { it == '`' || it == '~' } ?: return null
        var n = 0
        while (i + n < end && text[i + n] == c) n++
        if (n < 3) return null
        // A backtick fence's info string has no backtick: "```x```" on one line is inline code.
        if (c == '`' && text.substring(i + n, end).contains('`')) return null
        return c to n
    }

    /** A closing fence has nothing after the marker. */
    private fun fenceIsBare(text: String, start: Int, end: Int): Boolean {
        var i = start
        while (i < end && text[i] == ' ') i++
        val c = text.getOrNull(i) ?: return false
        while (i < end && text[i] == c) i++
        return text.substring(i, end).isBlank()
    }

    private fun isHeading(text: String, start: Int, end: Int): Boolean {
        var i = start
        while (i < end && i - start < 3 && text[i] == ' ') i++
        var n = 0
        while (i + n < end && text[i + n] == '#') n++
        if (n !in 1..6) return false
        val after = text.getOrNull(i + n)
        return i + n >= end || after == ' ' || after == '\t' || after == '\r'
    }

    private fun scanLine(text: String, start: Int, end: Int, out: MutableList<TagSpan>) {
        var i = start
        while (i < end) {
            val c = text[i]
            when {
                c == '\\' -> i += 2
                c == '`' -> {
                    var n = 0
                    while (i + n < end && text[i + n] == '`') n++
                    val close = findRun(text, i + n, end, n)
                    i = if (close < 0) i + n else close + n
                }
                c == '[' && text.getOrNull(i + 1) == '[' -> {
                    val close = text.indexOf("]]", i + 2).takeIf { it in 0 until end }
                    i = if (close == null) i + 2 else close + 2
                }
                c == ']' && text.getOrNull(i + 1) == '(' -> {
                    val close = text.indexOf(')', i + 2).takeIf { it in 0 until end }
                    i = if (close == null) i + 1 else close + 1
                }
                c == '<' && (text.getOrNull(i + 1)?.let { it.isLetter() || it == '/' || it == '!' } == true) -> {
                    val close = text.indexOf('>', i + 1).takeIf { it in 0 until end }
                    i = if (close == null) i + 1 else close + 1
                }
                startsAddress(text, i, start) -> {
                    while (i < end && !text[i].isWhitespace()) i++
                }
                c == '#' && startsTag(text, i, start) -> {
                    val stop = tagEnd(text, i + 1)
                    if (stop > i + 1) {
                        out.add(TagSpan(canonical(text.substring(i + 1, stop)), i + 1 until stop))
                        i = stop
                    } else i++
                }
                else -> i++
            }
        }
    }

    private fun findRun(text: String, from: Int, end: Int, size: Int): Int {
        var i = from
        while (i < end) {
            if (text[i] != '`') { i++; continue }
            var n = 0
            while (i + n < end && text[i + n] == '`') n++
            if (n == size) return i
            i += n
        }
        return -1
    }

    private fun startsAddress(text: String, i: Int, lineStart: Int): Boolean {
        if (i > lineStart && text[i - 1].isLetterOrDigit()) return false
        return text.startsWith("http://", i, ignoreCase = true) || text.startsWith("https://", i, ignoreCase = true) ||
            text.startsWith("www.", i, ignoreCase = true) || text.startsWith("mailto:", i, ignoreCase = true) ||
            text.startsWith("file:", i, ignoreCase = true)
    }

    private fun startsTag(text: String, i: Int, lineStart: Int): Boolean {
        if (i == lineStart) return true
        val before = text[i - 1]
        return before.isWhitespace() || before in "([{\"'“‘"
    }

    /** Tags in the `tags:` (or `tag:`) entry of the frontmatter held in `text[from, to)`. */
    private fun frontmatterTags(text: String, from: Int, to: Int): List<TagSpan> {
        if (to <= from) return emptyList()
        val found = ArrayList<TagSpan>()
        var pos = from
        var inList = false
        var first = true
        while (pos < to) {
            var lineEnd = text.indexOf('\n', pos)
            if (lineEnd < 0 || lineEnd >= to) lineEnd = to
            val bodyEnd = if (lineEnd > pos && text[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
            val offset = if (first && text.startsWith("﻿")) 1 else 0
            val line = text.substring(pos + offset, bodyEnd)
            if (!first && !line.startsWith(" ") && !line.startsWith("\t") && !line.startsWith("-")) inList = false
            val key = Regex("^(tags?)\\s*:(.*)$").find(line)
            if (key != null) {
                val valueStart = pos + offset + key.groups[2]!!.range.first
                val value = key.groupValues[2]
                inList = value.isBlank()
                if (!inList) items(text, valueStart, valueStart + value.length, found)
            } else if (inList) {
                val item = Regex("^\\s*-\\s+(.*)$").find(line)
                if (item != null) {
                    val s = pos + offset + item.groups[1]!!.range.first
                    items(text, s, s + item.groupValues[1].length, found)
                }
            }
            first = false
            pos = lineEnd + 1
        }
        return found
    }

    /** Splits a frontmatter value ("a, b", "[a, b]", "a b") into tags, dropping quotes and a leading `#`. */
    private fun items(text: String, from: Int, to: Int, out: MutableList<TagSpan>) {
        var i = from
        val limit = to
        while (i < limit) {
            val c = text[i]
            if (c.isWhitespace() || c == ',' || c == '[' || c == ']' || c == '"' || c == '\'') { i++; continue }
            var start = i
            if (text[start] == '#') start++
            val stop = tagEnd(text, start)
            if (stop > start && (stop >= limit || !isTagChar(text[stop]))) {
                out.add(TagSpan(canonical(text.substring(start, stop)), start until stop, frontmatter = true))
                i = stop
            } else {
                while (i < limit && !text[i].isWhitespace() && text[i] != ',' && text[i] != ']') i++
            }
        }
    }
}
