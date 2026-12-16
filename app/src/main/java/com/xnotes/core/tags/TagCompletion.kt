package com.xnotes.core.tags

import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.TextFlow

/** Completion of a `#tag` being typed in a typed note: finds it at the caret and ranks the known tags. */
object TagCompletion {
    /** An open completion: the `#` at [hash] in paragraph [para], and the name typed after it. */
    class Query(val para: Int, val hash: Int, val text: String, private val tokenEnd: Int = hash + text.length + 1) {
        /** The typed name, without the `#`. */
        val range: FlowRange get() = FlowRange(FlowPos(para, hash + 1), FlowPos(para, tokenEnd))
    }

    /** The tag the caret at [pos] is typing, or null. Never in code, maths or a heading. */
    fun queryAt(flow: TextFlow, pos: FlowPos): Query? {
        val para = flow.paragraphs.getOrNull(pos.para) ?: return null
        if (para.codeLang != null || para.headingLevel > 0) return null
        val text = para.plainText()
        if (pos.offset > text.length) return null
        val before = text.take(pos.offset)
        val hash = before.lastIndexOf('#')
        if (hash < 0) return null
        if (hash > 0 && !before[hash - 1].isWhitespace() && before[hash - 1] !in "([{\"'") return null
        val typed = before.substring(hash + 1)
        if (typed.any { !TagParser.isTagChar(it) }) return null
        val tokenEnd = maxOf(pos.offset, TagParser.tagEnd(text, hash + 1))
        val style = FlowEditor(flow).charStyleAt(FlowPos(pos.para, hash + 1))
        if (style.code || style.math) return null
        return Query(pos.para, hash, typed, tokenEnd)
    }

    /** Up to [limit] of [known] that start with [typed] (case-insensitively), most used first, the exact one left out. */
    fun suggest(known: List<Pair<String, Int>>, typed: String, limit: Int = 6): List<String> {
        val prefix = TagParser.canonical(typed)
        return known.asSequence()
            .filter { it.first.startsWith(prefix) && it.first != prefix }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.length }.thenBy { it.first })
            .map { it.first }.take(limit).toList()
    }

    /** The edit that puts [tag] in place of the typed name. */
    fun replace(flow: TextFlow, query: Query, tag: String) = FlowEditor(flow).replaceRange(query.range, tag, null)
}
