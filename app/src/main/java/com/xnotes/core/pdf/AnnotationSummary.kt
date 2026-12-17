package com.xnotes.core.pdf

import com.xnotes.core.md.PageLink
import com.xnotes.core.model.CommentThread
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.StickyItem
import com.xnotes.core.model.Stroke
import java.util.Locale

/**
 * The marks on a PDF gathered into one typed note: highlights, stickies, comments and a line for
 * the ink of each page, each ending in a `[[file.pdf#page=N&mark=id]]` link back to the page.
 * [entries] reads the marks off the pages, and [write] makes the note's text. Run again over an
 * existing note, [write] swaps each entry's block by the id its link carries, adds the new ones,
 * drops those whose mark is gone and leaves everything else the user typed where it is.
 */
object AnnotationSummary {
    enum class Kind { HIGHLIGHT, UNDERLINE, STRIKEOUT, SQUIGGLY, STICKY, COMMENT, INK }

    /** How the note is sorted: under a heading per page, or per colour. */
    enum class Group { PAGE, COLOUR }

    data class Options(
        val group: Group = Group.PAGE,
        val kinds: Set<Kind> = Kind.entries.toSet(),
        val includeMarkedText: Boolean = true,
    )

    /**
     * One mark. [id] is stable for the life of the mark, [page] counts from 1 in the PDF, [colour]
     * is a plain name, [text] what it holds and [note] the words attached to it. [y] orders marks
     * within a page, top first.
     */
    data class Entry(
        val id: String,
        val kind: Kind,
        val page: Int,
        val colour: String,
        val text: String,
        val note: String = "",
        val y: Double = 0.0,
        val created: Long = 0L,
    )

    // --- gathering ---

    /**
     * The marks of [pages] in reading order. A page's number is its place in the note, which is
     * the page the exported PDF shows it on, even after pages were inserted or reordered.
     */
    fun entries(pages: List<Page>): List<Entry> = buildList {
        for ((index, page) in pages.withIndex()) {
            val number = index + 1
            for (m in page.markups) {
                val highlight = m.type == MarkupType.HIGHLIGHT
                add(
                    Entry(
                        id = m.id, kind = when (m.type) {
                            MarkupType.HIGHLIGHT -> Kind.HIGHLIGHT
                            MarkupType.UNDERLINE -> Kind.UNDERLINE
                            MarkupType.STRIKEOUT -> Kind.STRIKEOUT
                            MarkupType.SQUIGGLY -> Kind.SQUIGGLY
                        }, page = number,
                        colour = if (highlight) colourName(m.color) else typeName(m.type),
                        text = m.text, note = m.note.orEmpty(),
                        y = m.quads.minOfOrNull { it.top.toDouble() } ?: 0.0, created = m.created,
                    ),
                )
            }
            var ink = false
            for (item in page.items) when (item) {
                is StickyItem -> {
                    val content = item.content
                    val text = listOf(content.title.trim(), content.text).filter { it.isNotBlank() }.joinToString("\n")
                    add(
                        Entry(
                            item.id, Kind.STICKY, number, content.color.id.replaceFirstChar { it.titlecase(Locale.ROOT) },
                            text, y = item.anchor.y, created = item.created,
                        ),
                    )
                }
                is CommentThread -> add(
                    Entry(
                        item.id, Kind.COMMENT, number, COMMENTS, commentText(item), note = item.quote,
                        y = item.anchor.y, created = item.created,
                    ),
                )
                is Stroke -> ink = true
                else -> Unit
            }
            if (ink) add(Entry(inkId(number), Kind.INK, number, DRAWINGS, "", y = Double.MAX_VALUE))
        }
    }.sortedWith(compareBy<Entry> { it.page }.thenBy { it.y }.thenBy { it.created }.thenBy { it.id })

    /** The stable id of the ink entry of [page]. */
    fun inkId(page: Int) = "ink-$page"

    private fun commentText(thread: CommentThread): String =
        thread.content.messages.joinToString("\n") { m -> if (m.author.isBlank()) m.text else "${m.author}: ${m.text}" }
            .let { if (thread.resolved) "$it\n(resolved)" else it }

    private const val COMMENTS = "Comments"
    private const val DRAWINGS = "Drawings"

    private fun typeName(type: MarkupType) = when (type) {
        MarkupType.UNDERLINE -> "Underline"
        MarkupType.STRIKEOUT -> "Strikeout"
        MarkupType.SQUIGGLY -> "Squiggly"
        MarkupType.HIGHLIGHT -> "Highlight"
    }

    /** A plain name for [c] by its hue. */
    fun colourName(c: Rgba): String {
        val r = c.r / 255.0
        val g = c.g / 255.0
        val b = c.b / 255.0
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        if (max < 0.2) return "Black"
        if (d < 0.12) return if (max > 0.85) "White" else "Grey"
        val hue = 60.0 * when (max) {
            r -> ((g - b) / d).mod(6.0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return when {
            hue < 15 || hue >= 345 -> "Red"
            hue < 45 -> "Orange"
            hue < 70 -> "Yellow"
            hue < 165 -> "Green"
            hue < 200 -> "Teal"
            hue < 260 -> "Blue"
            hue < 290 -> "Purple"
            else -> "Pink"
        }
    }

    // --- writing ---

    /** The marks [options] asks for. */
    fun select(entries: List<Entry>, options: Options): List<Entry> =
        entries.filter { it.kind in options.kinds }

    /**
     * The note's text for [entries] of the PDF called [pdfName] (with its extension). [existing] is the
     * note as it is now, or null for a first run; [title] heads a new note.
     */
    fun write(existing: String?, entries: List<Entry>, pdfName: String, title: String, options: Options = Options()): String {
        val chosen = select(entries, options).distinctBy { it.id }.sortedWith(order(options.group))
        val blocks = chosen.associate { it.id to block(it, pdfName, options.includeMarkedText) }
        if (existing == null) return fresh(chosen, blocks, title, options.group)
        return merge(existing.replace("\r\n", "\n"), chosen, blocks, options.group, pdfName)
    }

    /** The ids of the entries a note carries, in the order they stand. */
    fun idsIn(text: String): List<String> = text.lines().mapNotNull { MARK.find(it)?.groupValues?.get(1) }.distinct()

    private fun order(group: Group): Comparator<Entry> = when (group) {
        Group.PAGE -> compareBy<Entry> { it.page }.thenBy { it.y }.thenBy { it.created }.thenBy { it.id }
        Group.COLOUR -> compareBy<Entry> { colourRank(it.colour) }.thenBy { it.page }.thenBy { it.y }.thenBy { it.created }.thenBy { it.id }
    }

    private val COLOUR_ORDER = listOf(
        "Yellow", "Green", "Blue", "Pink", "Orange", "Purple", "Red", "Teal", "Peach", "Lilac", "Mint",
        "Grey", "Black", "White",
    )

    private fun colourRank(name: String): Int {
        val i = COLOUR_ORDER.indexOf(name)
        return when {
            i >= 0 -> i
            name == COMMENTS -> 100
            name == DRAWINGS -> 101
            else -> 50
        }
    }

    private fun heading(e: Entry, group: Group) = if (group == Group.PAGE) "## Page ${e.page}" else "## Colour: ${e.colour}"

    private val MARK = Regex("""\[\[[^\[\]\n]*?#page=\d+&mark=([A-Za-z0-9_.-]+)(?:\|[^\[\]\n]*)?]]""")
    private val MANAGED_HEADING = Regex("""^## (Page \d+|Colour: .+)$""")
    private val PAGE_HEADING = Regex("""^## Page (\d+)$""")

    private val MARKUP_KINDS = setOf(Kind.HIGHLIGHT, Kind.UNDERLINE, Kind.STRIKEOUT, Kind.SQUIGGLY)

    private fun block(e: Entry, pdfName: String, includeMarkedText: Boolean): List<String> {
        val link = PageLink.link(pdfName, e.page, e.id, "p. ${e.page}")
        val lines = mutableListOf<String>()
        fun quote(text: String) {
            for (line in text.trim().lines()) lines.add(("> " + neutral(line.trim())).trimEnd())
        }
        when (e.kind) {
            Kind.INK -> lines.add("> Drawing on page ${e.page} — $link")
            else -> {
                val markup = e.kind in MARKUP_KINDS
                if (e.text.isNotBlank() && (!markup || includeMarkedText)) quote(e.text)
                if (e.kind == Kind.COMMENT) {
                    if (includeMarkedText && e.note.isNotBlank()) quote("On: " + e.note)
                } else if (e.note.isNotBlank()) quote("Note: " + e.note)
                val label = when (e.kind) {
                    Kind.HIGHLIGHT -> "${e.colour} highlight"
                    Kind.STICKY -> "${e.colour} sticky"
                    Kind.COMMENT -> "Comment"
                    else -> e.colour
                }
                lines.add("> *$label* — $link")
            }
        }
        return lines
    }

    /** Text carried into the note must not turn into a link or a marker of its own. */
    private fun neutral(s: String) = s.replace("[[", "[ [").replace("]]", "] ]")

    private fun fresh(chosen: List<Entry>, blocks: Map<String, List<String>>, title: String, group: Group): String {
        val out = mutableListOf("# $title")
        var last: String? = null
        for (e in chosen) {
            val h = heading(e, group)
            if (h != last) {
                out.add("")
                out.add(h)
                last = h
            }
            out.add("")
            out.addAll(blocks.getValue(e.id))
        }
        return out.joinToString("\n") + "\n"
    }

    /** Only a generated footer for this PDF owns a block. Ordinary quoted links belong to the user. */
    private class Span(val start: Int, val end: Int, val id: String, val heading: String?)
    private val FOOTER = Regex("""> (?:\*(?:[A-Za-z]+ (?:highlight|sticky)|Comment|Underline|Strikeout|Squiggly)\*|Drawing on page \d+) — """)

    private val CODE_FENCE = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")

    private data class FenceScan(val visible: List<String?>, val openAt: Int?)

    /** Fences can be longer than three characters so their contents can include shorter fences. */
    private fun scanFences(lines: List<String>): FenceScan {
        var fence: String? = null
        var openAt: Int? = null
        val visible = lines.mapIndexed { index, line ->
            val match = CODE_FENCE.matchEntire(line)
            val marker = match?.groupValues?.get(1)
            val tail = match?.groupValues?.get(2).orEmpty()
            val open = fence
            when {
                open != null -> {
                    if (marker != null && marker[0] == open[0] && marker.length >= open.length && tail.isBlank()) {
                        fence = null
                        openAt = null
                    }
                    null
                }
                marker != null && (marker[0] == '~' || '`' !in tail) -> {
                    fence = marker
                    openAt = index
                    null
                }
                else -> line
            }
        }
        return FenceScan(visible, openAt)
    }

    private fun spans(lines: List<String>, pdfName: String): List<Span> {
        val target = PageLink.address(pdfName, 1).substringBefore('#')
        val found = mutableListOf<Span>()
        var heading: String? = null
        var start = 0
        for ((index, line) in scanFences(lines).visible.withIndex()) {
            if (line == null) {
                start = index + 1
                continue
            }
            if (line.startsWith("#")) heading = line
            if (!line.startsWith(">")) {
                start = index + 1
                continue
            }
            val mark = MARK.find(line) ?: continue
            if (!FOOTER.matches(line.take(mark.range.first)) || mark.range.last != line.lastIndex ||
                !mark.value.startsWith("[[$target#page=")) continue
            found.add(Span(start, index + 1, mark.groupValues[1], heading))
            start = index + 1
        }
        return found
    }

    private fun merge(existing: String, chosen: List<Entry>, blocks: Map<String, List<String>>, group: Group, pdfName: String): String {
        var lines = existing.removeSuffix("\n").lines().toMutableList()
        // Swap or drop the blocks already there, last first so the earlier spans keep their places.
        val seen = HashSet<String>()
        val previous = spans(lines, pdfName)
        if (previous.isEmpty() && chosen.isEmpty()) return existing
        val headings = chosen.associate { it.id to heading(it, group) }
        for (span in previous.asReversed()) {
            val replacement = blocks[span.id]?.takeIf { headings[span.id] == span.heading }
            if (replacement != null && seen.add(span.id)) {
                repeat(span.end - span.start) { lines.removeAt(span.start) }
                lines.addAll(span.start, replacement)
            } else {
                // A mark that is gone, or a copy of one: drop it with the blank line before it.
                repeat(span.end - span.start) { lines.removeAt(span.start) }
                if (span.start > 0 && lines.getOrNull(span.start - 1)?.isBlank() == true &&
                    (span.start >= lines.size || lines[span.start].isBlank())
                ) lines.removeAt(span.start - 1)
            }
        }
        val present = spans(lines, pdfName).map { it.id }.toSet()
        for (e in chosen) {
            if (e.id in present) continue
            lines = insert(lines, e, blocks.getValue(e.id), group, pdfName)
        }
        lines = dropEmptySections(lines, previous.mapNotNull { it.heading }.toSet())
        return lines.joinToString("\n").trimEnd('\n') + "\n"
    }

    private fun insert(lines: MutableList<String>, e: Entry, block: List<String>, group: Group, pdfName: String): MutableList<String> {
        val h = heading(e, group)
        val (visible, openFence) = scanFences(lines)
        val at = visible.indexOfFirst { it?.trimEnd() == h }
        if (at < 0) {
            // A new section: before the first page after it when going by page, else at the end.
            val nextPage = if (group == Group.PAGE) {
                visible.indices.firstOrNull { i ->
                    val number = visible[i]?.let(PAGE_HEADING::matchEntire)?.groupValues?.get(1)?.toIntOrNull()
                    number != null && number > e.page
                }
            } else null
            // An unfinished code block takes the rest of the note, including anything appended.
            val before = nextPage ?: openFence
            val section = listOf(h, "") + block + ""
            if (before == null) {
                while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
                if (lines.isNotEmpty()) lines.add("")
                lines.addAll(section.dropLast(1))
            } else lines.addAll(before, section)
            return lines
        }
        var end = at + 1
        while (end < visible.size && visible[end]?.startsWith("#") != true) end++
        // After the section's last block when it has one, else straight under the heading.
        val last = spans(lines, pdfName).lastOrNull { it.start > at && it.end <= end }
        val insertAt = last?.end ?: (at + 1)
        val add = mutableListOf<String>()
        add.add("")
        add.addAll(block)
        if (insertAt < lines.size && lines[insertAt].isNotBlank()) add.add("")
        lines.addAll(insertAt, add)
        return lines
    }

    private fun dropEmptySections(lines: MutableList<String>, previous: Set<String>): MutableList<String> {
        val headings = scanFences(lines).visible.mapIndexedNotNull { i, line -> i.takeIf { line?.startsWith("#") == true } }
        for ((index, start) in headings.withIndex().reversed()) {
            val heading = lines[start]
            if (heading !in previous || !MANAGED_HEADING.matches(heading)) continue
            val end = headings.getOrElse(index + 1) { lines.size }
            if ((start + 1 until end).all { lines[it].isBlank() }) {
                repeat(end - start) { lines.removeAt(start) }
            }
        }
        return lines
    }
}
