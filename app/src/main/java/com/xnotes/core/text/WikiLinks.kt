package com.xnotes.core.text

import com.xnotes.core.pdf.TextLink

/** Supplies note names and destinations available to the editor. */
fun interface WikiLinkLookup {
    fun notes(): List<WikiNote>
}

data class WikiNote(val name: String, val destination: String)

object WikiLinks {
    private const val PREFIX = "xnotes-wiki:"
    private val link = Regex("""\[\[([^\[\]\n]+)\]\]""")

    data class Query(val range: FlowRange, val text: String)

    fun target(uri: String): String? = uri.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)

    fun find(text: String): List<TextLink> = link.findAll(text).mapNotNull { match ->
        val name = match.groupValues[1].trim()
        if (name.isEmpty()) null else TextLink(match.range.first, match.range.last + 1, PREFIX + name)
    }.toList()

    fun queryAt(flow: TextFlow, pos: FlowPos): Query? {
        val para = flow.paragraphs.getOrNull(pos.para) ?: return null
        if (para.codeLang != null) return null
        val text = para.plainText()
        if (pos.offset !in 0..text.length) return null
        val before = text.take(pos.offset)
        val start = before.lastIndexOf("[[")
        if (start < 0) return null
        val query = before.substring(start + 2)
        if (query.length > 120 || query.any { it == '[' || it == ']' }) return null
        val after = text.drop(pos.offset)
        val close = after.indexOf("]]")
        if (close >= 0 && after.take(close).none { it == '[' || it == ']' }) return null
        if (para.runs.any { (it.style.code || it.style.math) && it.text.contains("[[") }) return null
        return Query(FlowRange(FlowPos(pos.para, start), pos), query)
    }

    fun suggestions(lookup: WikiLinkLookup, query: String, limit: Int = 6): List<WikiNote> =
        lookup.notes().asSequence()
            .filter { it.name.none { ch -> ch == '[' || ch == ']' || ch == '\n' } && it.name.contains(query, ignoreCase = true) }
            .sortedWith(compareBy<WikiNote> { !it.name.startsWith(query, ignoreCase = true) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .take(limit)
            .toList()
}
