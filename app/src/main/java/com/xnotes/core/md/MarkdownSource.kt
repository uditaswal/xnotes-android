package com.xnotes.core.md

import com.xnotes.core.model.Rgba
import com.xnotes.core.text.MarkdownParser
import com.xnotes.core.text.TextFlow

/** The original bytes as text, with frontmatter held apart from the editable flow. */
class MarkdownSource(val text: String) {
    private val bom = if (text.startsWith('\uFEFF')) "\uFEFF" else ""
    private val content = text.removePrefix(bom)
    private val lines = Regex("[^\\r\\n]*(?:\\r\\n|\\n|\\r|$)").findAll(content)
    private val opening = lines.firstOrNull()?.takeIf { it.value.lineBody() == "---" && it.value != "---" }
    private val closing = opening?.let {
        lines.drop(1).firstOrNull { line -> line.value.lineBody().trimEnd() in setOf("---", "...") }
    }
    private val frontmatter = closing?.let { content.substring(0, it.range.last + 1) }.orEmpty()
    val body: String = content.substring(frontmatter.length)
    private val newline = if (opening?.value?.endsWith("\r\n") == true) "\r\n" else "\n"
    private val canonical by lazy { MarkdownWriter.write(flow()) }
    private val digest by lazy {
        java.security.MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Last body read or committed by this editing session, independent of frontmatter edits. */
    @Volatile private var savedBody: String? = null
    var knownBody: String
        get() = savedBody ?: digest
        set(value) { savedBody = value }
    fun changedSince(last: MarkdownSource): Boolean = digest != last.knownBody
    fun rememberSaved(saved: MarkdownSource) { knownBody = saved.digest }

    fun flow(): TextFlow = TextFlow().also {
        it.paragraphs.addAll(MarkdownParser.parse(body, portable = true))
    }

    fun render(flow: TextFlow, latest: MarkdownSource = this, settings: Map<String, String> = emptyMap()): String? {
        val markdown = MarkdownWriter.write(flow)
        val header = latest.patch(settings) ?: return null
        val edited = if (markdown == canonical) body else markdown
        val separator = if (header.isNotEmpty() && edited.isNotEmpty() && !header.endsWith('\n') && !header.endsWith('\r')) newline else ""
        return latest.bom + header + separator + edited
    }

    fun update(settings: Map<String, String>): String? = patch(settings)?.let { bom + it + body }

    /** The top-level title in a portable note's frontmatter, if supplied. */
    fun title(): String? = lines.takeWhile { it.range.first < frontmatter.length }
        .map { it.value.lineBody() }
        .firstOrNull { it.substringBefore(':').trimEnd() == "title" && ':' in it }
        ?.let { scalar(it.substringAfter(':')).takeIf(String::isNotBlank) }

    fun setting(key: String): String? {
        val section = section() ?: return null
        val inline = inlineMap(section.header.value)
        if (inline != null) return inline.fields[key]?.let { range -> scalar(section.header.value.substring(range)) }
        val indent = section.entries.filter { it.value.lineBody().trimStart().firstOrNull()?.let { c -> c != '#' } == true }
            .minOfOrNull { it.value.indexOfFirst { c -> c != ' ' } } ?: return null
        val entry = section.entries.firstOrNull { it.value.take(indent) == " ".repeat(indent) && scalar(it.value.drop(indent).substringBefore(':')) == key } ?: return null
        return scalar(entry.value.lineBody().substringAfter(':').trim())
    }

    private class Section(val header: MatchResult, val entries: List<MatchResult>)

    private fun section(): Section? {
        val header = lines.takeWhile { it.range.first < frontmatter.length }
            .firstOrNull { XNOTES.matches(it.value.lineBody()) } ?: return null
        val entries = lines.dropWhile { it.range.first <= header.range.first }
            .takeWhile { it.range.first < (closing?.range?.first ?: 0) &&
                (it.value.startsWith(' ') || it.value.isBlank() || it.value.startsWith('#')) }
            .toList()
        return Section(header, entries)
    }

    private fun patch(settings: Map<String, String>): String? {
        val changes = settings.filter { (key, value) -> setting(key) != scalar(value) }
        if (changes.isEmpty()) return frontmatter
        val section = section()
        if (section == null) {
            val addition = "xnotes:$newline" + changes.entries.joinToString("") { "  ${it.key}: ${it.value}$newline" }
            val at = closing?.range?.first ?: return "---$newline$addition---$newline"
            return frontmatter.substring(0, at) + addition + frontmatter.substring(at)
        }

        val inline = inlineMap(section.header.value)
        if (inline != null) {
            val edited = StringBuilder(frontmatter)
            val offset = section.header.range.first
            val pending = changes.filterKeys { it !in inline.fields }
            if (pending.isNotEmpty()) {
                val before = section.header.value.substring(0, inline.close).trimEnd()
                val separator = if (before.endsWith('{') || before.endsWith(',')) "" else ", "
                val fields = pending.entries.joinToString(", ") { "${it.key}: ${it.value}" }
                edited.insert(offset + inline.close, separator + fields)
            }
            for ((key, range) in inline.fields.entries.sortedByDescending { it.value.first }) {
                changes[key]?.let { edited.replace(offset + range.first, offset + range.last + 1, it) }
            }
            return edited.toString()
        }
        val tail = section.header.value.lineBody().substringAfter(':').trim()
        if (tail.isNotEmpty() && !tail.startsWith('#')) return null
        val indent = section.entries.mapNotNull {
            val value = it.value.lineBody()
            value.indexOfFirst { c -> c != ' ' }.takeIf { start -> start > 0 && value[start] != '#' }
        }.minOrNull() ?: 2
        val padding = " ".repeat(indent)
        if (section.entries.any { it.value.startsWith("$padding- ") }) return null
        val headerEnd = section.header.range.last + 1
        val edited = StringBuilder(frontmatter)
        val missing = changes.toMutableMap()
        for (line in section.entries.asReversed()) {
            if (!line.value.startsWith(padding) || line.value.getOrNull(indent)?.isWhitespace() != false) continue
            val key = scalar(line.value.substring(indent).substringBefore(':'))
            val value = missing.remove(key) ?: continue
            val raw = line.value.lineBody()
            val oldValue = raw.substringAfter(':').trim()
            if (oldValue.isEmpty() || oldValue.startsWith('|') || oldValue.startsWith('>')) return null
            val comment = raw.substring(commentStart(raw))
            val end = line.range.first + raw.length
            edited.replace(line.range.first, end, "$padding$key: $value$comment")
        }
        edited.insert(headerEnd, missing.entries.joinToString("") { "$padding${it.key}: ${it.value}$newline" })
        return edited.toString()
    }

    private class InlineMap(val close: Int, val fields: Map<String, IntRange>)

    private fun inlineMap(header: String): InlineMap? {
        val end = commentStart(header.lineBody())
        val mapStart = header.indexOf(':') + 1
        val open = (mapStart until end).firstOrNull { !header[it].isWhitespace() } ?: return null
        val close = (end - 1 downTo open).firstOrNull { !header[it].isWhitespace() } ?: return null
        if (header[open] != '{' || header[close] != '}' || close <= open) return null
        val fields = linkedMapOf<String, IntRange>()
        var depth = 0
        var start = open + 1
        var colon = -1
        fun field(endIndex: Int): Boolean {
            if (header.substring(start, endIndex).isBlank()) return true
            if (colon < 0) return false
            val first = (colon + 1 until endIndex).firstOrNull { !header[it].isWhitespace() } ?: return false
            val last = (endIndex - 1 downTo first).first { !header[it].isWhitespace() }
            fields[scalar(header.substring(start, colon))] = first..last
            return true
        }
        for (index in outsideQuotes(header, open + 1, close)) when (header[index]) {
            '[', '{' -> depth++
            ']', '}' -> depth--
            ':' -> if (depth == 0 && colon == -1) colon = index
            ',' -> if (depth == 0) {
                if (!field(index)) return null
                start = index + 1
                colon = -1
            }
        }
        return if (depth == 0 && field(close)) InlineMap(close, fields) else null
    }

    companion object {
        private val XNOTES = Regex("""(?:xnotes|'xnotes'|"xnotes")\s*:.*""")
        private fun String.lineBody() = trimEnd('\r', '\n')

        private fun outsideQuotes(text: String, start: Int = 0, end: Int = text.length) = sequence {
            var quote: Char? = null
            var index = start
            while (index < end) {
                val char = text[index]
                when {
                    quote == '"' && char == '\\' -> index++
                    quote == '\'' && char == '\'' && index + 1 < end && text[index + 1] == '\'' -> index++
                    quote == char -> quote = null
                    quote == null && (char == '\'' || char == '"') &&
                        (index == start || text[index - 1] in " :,\t{[") -> quote = char
                    quote == null -> yield(index)
                }
                index++
            }
        }

        private fun commentStart(value: String): Int {
            val hash = outsideQuotes(value).firstOrNull { value[it] == '#' && (it == 0 || value[it - 1].isWhitespace()) }
                ?: return value.length
            var start = hash
            while (start > 0 && value[start - 1].isWhitespace()) start--
            return start
        }

        private fun scalar(value: String): String =
            value.substring(0, commentStart(value)).trim().removeSurrounding("\"").removeSurrounding("'")

        fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\r", "\\r").replace("\n", "\\n") + "\""

        fun colour(value: Rgba?): String = value?.let { quoted("#%08x".format(it.toArgb())) } ?: "null"
    }
}
