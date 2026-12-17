package com.xnotes.core.md

import com.xnotes.core.tags.TagParser
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TableBlock
import com.xnotes.core.text.TextFlow

/** Writes a flow as portable Markdown, using its paragraph and inline structure. Hash escapes in a
 *  changed flow cannot reveal whether an older literal hash was intentional; an unchanged source is
 *  kept verbatim by [MarkdownSource]. */
object MarkdownWriter {
    fun write(flow: TextFlow): String {
        val paragraphs = flow.paragraphs
        val cells = CellIndex(paragraphs)
        val out = StringBuilder()
        var index = 0
        var quote: com.xnotes.core.text.FlowQuote? = null
        var previous: Paragraph? = null
        val lists = mutableListOf<Int>()
        val numbers = mutableMapOf<Int, Int>()
        fun line(value: String) {
            if (quote != null) out.append(if (value.isEmpty()) ">" else "> ")
            out.append(value).append('\n')
        }

        while (index < paragraphs.size) {
            val p = paragraphs[index]
            val prev = previous
            if (p.quote !== quote) {
                if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n')
                quote = p.quote
                quote?.kind?.let { kind ->
                    val toggle = quote?.takeIf { it.toggle }
                    // A toggle block is Obsidian's foldable callout: `[!note]- Title`.
                    val fold = if (toggle == null) "" else (if (toggle.startsFolded) "-" else "+") +
                        (toggle.title?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
                    line("[!${kind.id}]$fold")
                }
                lists.clear()
                numbers.clear()
            }
            if (p.breakBefore) {
                line("")
                line("\\pagebreak")
                line("")
            }
            val table = cells.blockAt(index)
            val lang = p.codeLang
            val inList = p.list != ListKind.NONE || p.indent > 0 && lists.isNotEmpty()
            if (!inList) {
                lists.clear()
                numbers.clear()
            }
            if (p.headingLevel == 0 && p.list == ListKind.NONE && p.indent == 0 &&
                p.runs.isNotEmpty() && prev?.headingLevel == 0 && prev.list != ListKind.NONE && p.quote === prev.quote
            ) line("")
            when {
                table != null -> {
                    if (out.isNotEmpty() && !out.endsWith("\n\n")) line("")
                    writeTable(table, paragraphs, ::line)
                    index = table.last
                    if (paragraphs.getOrNull(index + 1)?.let { it.length > 0 || it.rule } == true) line("")
                }
                lang != null -> {
                    val code = mutableListOf<String>()
                    while (index < paragraphs.size) {
                        val next = paragraphs[index]
                        if (next.codeLang != lang || next.indent != p.indent ||
                            (code.isNotEmpty() && next.breakBefore)) break
                        code += next.plainText()
                        index++
                    }
                    index--
                    val fence = "`".repeat(maxOf(3, ticks(code.joinToString("\n")) + 1))
                    val pad = " ".repeat(lists.take(p.indent).sum())
                    line("$pad$fence$lang")
                    code.forEach { line(pad + it) }
                    line(pad + fence)
                }
                p.rule -> {
                    if (out.isNotEmpty() && !out.endsWith("\n\n")) line("")
                    line(" ".repeat(lists.take(p.indent).sum()) + "***")
                }
                p.list != ListKind.NONE -> {
                    val depth = p.indent.coerceIn(0, lists.size)
                    while (lists.size > depth) lists.removeAt(lists.lastIndex)
                    numbers.keys.removeAll { it > depth }
                    if (p.list != ListKind.ORDERED) numbers.remove(depth)
                    val marker = when (p.list) {
                        ListKind.ORDERED -> {
                            val n = p.listStart ?: numbers[depth] ?: 1
                            numbers[depth] = n + 1
                            "$n. "
                        }
                        ListKind.CHECK -> if (p.checked) "- [x] " else "- [ ] "
                        else -> "- "
                    }
                    val pad = " ".repeat(lists.sum())
                    lists += if (p.list == ListKind.CHECK) 2 else marker.length
                    line(pad + marker + heading(p) + inline(p.runs, p.headingLevel > 0))
                }
                else -> {
                    val text = (if (p.headingLevel == 0 && p.runs.none { it.style.link != null }) Embeds.raw(p.plainText()) else null)
                        ?: inline(p.runs, p.headingLevel > 0)
                    val math = p.runs.singleOrNull()?.takeIf { it.style.mathDisplay }
                    val pad = " ".repeat(lists.take(p.indent).sum())
                    when {
                        math != null -> {
                            line(pad + "\$\$")
                            math.text.lineSequence().forEach { line(pad + it) }
                            line(pad + "\$\$")
                        }
                        text.isEmpty() -> line("")
                        else -> {
                            if (prev != null && prev.quote === quote && prev.codeLang == null && !prev.rule &&
                                prev.table == null && prev.runs.singleOrNull()?.style?.mathDisplay != true && prev.length > 0 && p.headingLevel == 0 &&
                                (prev.list == ListKind.NONE && prev.headingLevel == 0 || p.indent > prev.indent)
                            ) {
                                // Two flow lines are a hard break. A blank flow line is a paragraph break.
                                if (out.endsWith("\n") && !out.endsWith("\n\n")) out.insert(out.length - 1, "  ")
                            }
                            line(pad + heading(p) + safeProse(text))
                        }
                    }
                }
            }
            previous = paragraphs[index]
            index++
        }
        return if (out.isBlank()) "" else out.toString().trimEnd('\n') + "\n"
    }

    private fun heading(p: Paragraph): String =
        if (p.headingLevel > 0) "#".repeat(p.headingLevel.coerceAtMost(6)) + " " else ""

    private fun writeTable(table: TableBlock, paragraphs: List<Paragraph>, line: (String) -> Unit) {
        fun row(values: List<String>) = line(values.joinToString(" | ", "| ", " |"))
        for (r in 0 until table.rows) {
            row(List(table.cols) { c ->
                if (!table.hasCell(r, c)) "" else {
                    (table.cellFirstPara(r, c)..table.cellLastPara(r, c)).joinToString("<br>") {
                        inline(paragraphs[it].runs, false).replace(Regex("(?<![\\\\])\\|"), "\\\\|")
                    }
                }
            })
            if (r == 0) row(List(table.cols) { c ->
                when (if (table.hasCell(0, c)) paragraphs[table.cellFirstPara(0, c)].align else ParaAlign.LEFT) {
                    ParaAlign.CENTER -> ":---:"
                    ParaAlign.RIGHT -> "---:"
                    else -> "---"
                }
            })
        }
    }

    /** A link with an escaped label and a destination that can contain spaces or parentheses. */
    fun link(label: String, destination: String, image: Boolean = false): String =
        (if (image) "!" else "") + "[${escape(label, prefix = "[")}](${destination(destination)})"

    private fun destination(value: String): String {
        val safe = value.replace("\\", "\\\\").replace("&", "&amp;")
            .replace("<", "&lt;").replace(">", "&gt;").replace("\n", "%0A").replace("\r", "%0D")
        return if (safe.any { it.isWhitespace() || it == '(' || it == ')' }) "<$safe>" else safe
    }

    private fun inline(runs: List<Run>, heading: Boolean): String = buildString {
        var index = 0
        while (index < runs.size) {
            val start = index
            val target = runs[index].style.link
            index++
            if (target != null && MarkdownLinks.wikiSource(target) == null && MarkdownLinks.imageDestination(target) == null) {
                while (index < runs.size && runs[index].style.link == target) index++
            }
            val group = runs.subList(start, index)
            val wiki = MarkdownLinks.wikiSource(target)
            val image = MarkdownLinks.imageDestination(target)
            when {
                wiki != null -> {
                    val run = group.single()
                    val label = run.text
                    val written = if (label == MarkdownLinks.wikiLabel(wiki)) wiki
                    else MarkdownLinks.wikiAddress(wiki) + "|" + label.replace(']', ' ').replace('[', ' ')
                    if (run.style.underline) append("<u>")
                    append("[[$written]]")
                    if (run.style.underline) append("</u>")
                }
                image != null -> group.single().text.removePrefix("\uFFFC").split('\uFFFC').forEach {
                    append(link(it, image, image = true))
                }
                target != null -> {
                    val label = styled(group, heading)
                    val address = MarkdownLinks.relativeDestination(target) ?: target
                    append("[$label](${destination(address)})")
                }
                else -> {
                    while (index < runs.size && runs[index].style.link == null) index++
                    append(styled(runs.subList(start, index), heading))
                }
            }
        }
    }

    private fun styled(runs: List<Run>, heading: Boolean): String = buildString {
        var open = emptyList<String>()
        for ((index, run) in runs.withIndex()) {
            val s = run.style
            val text = run.text
            if (text.isEmpty()) continue
            val wanted = marks(s, heading)
            val following = runs.getOrNull(index + 1)?.let { marks(it.style, heading) }.orEmpty()
            val common = open.zip(wanted).takeWhile { (a, b) -> a == b }.size
            for (mark in open.drop(common).asReversed()) append(closingMark(mark))
            val trimmed = text.trim()
            if (trimmed.isEmpty() && !s.code && !s.math) {
                append(text)
                open = open.take(common)
                continue
            }
            val leading = text.takeWhile(Char::isWhitespace)
            val trailing = text.takeLastWhile(Char::isWhitespace)
            if (!s.code && !s.math) append(leading)
            for (mark in wanted.drop(common)) append(mark)
            val body = if (s.code || s.math) text else trimmed
            when {
                s.math -> {
                    val delim = if (s.mathDisplay) "\$\$" else "\$"
                    append(delim).append(body).append(delim)
                }
                s.code -> {
                    val fence = "`".repeat(ticks(body) + 1)
                    val pad = if (body.startsWith('`') || body.endsWith('`') ||
                        body.startsWith(' ') && body.endsWith(' ') && body.isNotBlank()) " " else ""
                    append(fence).append(pad).append(body).append(pad).append(fence)
                }
                else -> {
                    val maybeTag = !heading && ('#' in body || ('_' in body && hasTagPrefixAtEnd(this)))
                    if (maybeTag) append(escape(body, prefix = toString()))
                    else append(escape(body, allowTags = false))
                }
            }
            val keep = wanted.zip(following).takeWhile { (a, b) -> a == b }.size
            for (mark in wanted.drop(keep).asReversed()) append(closingMark(mark))
            open = wanted.take(keep)
            if (!s.code && !s.math) append(trailing)
        }
        for (mark in open.asReversed()) append(closingMark(mark))
    }

    private fun closingMark(mark: String): String = if (mark == "<u>") "</u>" else mark

    private fun marks(s: CharStyle, heading: Boolean): List<String> = buildList {
        if (s.underline) add("<u>")
        if (s.bold && !heading) add("**")
        if (s.italic) add("*")
        if (s.strike) add("~~")
        if (s.highlight != null) add("==")
    }

    private fun ticks(text: String): Int = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0

    private fun safeProse(text: String): String {
        val match = BLOCK_MARKER.find(text) ?: return text
        val marker = match.range.last
        return text.substring(0, marker) + "\\" + text.substring(marker)
    }

    private val BLOCK_MARKER = Regex("^(?:-(?=(?: *-){2,} *$)|[+-](?= +|$)|[0-9]{1,9}[.)](?= +|$))")

    /** Escapes Markdown punctuation but keeps hashes that [TagParser] recognizes in prose. */
    private fun escape(
        text: String,
        prefix: String = "",
        allowTags: Boolean = true,
    ): String {
        val checkTags = allowTags && ('#' in text || ('_' in text && hasTagPrefixAtEnd(prefix)))
        val source = prefix + text
        val tagChars = if (checkTags) TagParser.inText(source)
            .filter { tag -> tagCanStayRaw(source, tag) }
            .flatMap { (it.range.first - 1..it.range.last).asSequence() }
            .map { it - prefix.length }
            .filter { it in text.indices }
            .toSet()
        else emptySet()
        return buildString {
            for ((index, c) in text.withIndex()) {
                if (c in "\\`*_[]<>&#~|=$" && index !in tagChars) append('\\')
                append(c)
            }
        }
    }

    /** Whether [text] ends in a tag prefix that can continue with an underscore in the next run. */
    private fun hasTagPrefixAtEnd(text: CharSequence): Boolean {
        val hash = text.lastIndexOf('#')
        if (hash < 0 || hash == text.lastIndex) return false
        if (hash > 0 && !(text[hash - 1].isWhitespace() || text[hash - 1] in "([{\"'“‘")) return false
        for (i in hash + 1 until text.length) if (!TagParser.isTagChar(text[i])) return false
        return true
    }

    /** Underscores at the edge of a tag can become CommonMark emphasis when left raw. */
    private fun tagCanStayRaw(source: String, tag: com.xnotes.core.tags.TagSpan): Boolean =
        tag.range.all { index ->
            source[index] != '_' || (index > tag.range.first && index < tag.range.last &&
                source[index - 1].isLetterOrDigit() && source[index + 1].isLetterOrDigit())
        }
}
