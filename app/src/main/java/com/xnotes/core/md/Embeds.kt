package com.xnotes.core.md

import java.util.Locale

/**
 * Obsidian's embeds: `![[note]]`, `![[note#heading]]`, `![[note#^block]]` and `![[scan.pdf#page=3]]`.
 * An embed is a paragraph holding nothing else. This file reads the syntax and cuts the wanted
 * section out of the target's Markdown; showing it is the flow engine's job (`FlowEmbed`).
 */
object Embeds {
    /** How many notes deep embeds are followed. The one after is cut off with a notice. */
    const val MAX_DEPTH = 3

    enum class Kind { NOTE, IMAGE, PDF }

    /** Why an embed is not shown: it would lead back to itself, or it is nested too deep. */
    enum class Cut { CYCLE, DEPTH }

    /**
     * What an embed points at. [headings] is the path after `#` (more than one for `#A#B`), [block]
     * the id after `#^`, [page] the 1-based page of a PDF.
     */
    data class Ref(
        val target: String,
        val headings: List<String> = emptyList(),
        val block: String? = null,
        val page: Int? = null,
    ) {
        val kind: Kind get() = kindOf(target)

        /** The file name to look for: a note without its `.md`, a picture or PDF with its extension. */
        val name: String get() = if (kind == Kind.NOTE) target.removeSuffix(".md").removeSuffix(".MD") else target

        /** Stable identity for caches and the cycle guard: the target and its section, lower-cased. */
        val key: String get() = (name + section()).lowercase(Locale.ROOT)

        /** The note's identity alone, whatever section is wanted. */
        val noteKey: String get() = name.lowercase(Locale.ROOT)

        /** What the frame's title row shows: the note, then its section. */
        val label: String get() = name + section(" > ")

        /** True when the whole target is wanted. */
        val whole: Boolean get() = headings.isEmpty() && block == null

        private fun section(sep: String = "#"): String = when {
            block != null -> "$sep^$block"
            headings.isNotEmpty() -> headings.joinToString("") { "$sep$it" }
            page != null -> "$sep" + "page=$page"
            else -> ""
        }
    }

    private val EMBED_LINE = Regex("""^!\[\[([^\[\]\n]+)]]$""")
    private val IMAGES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif")

    fun kindOf(target: String): Kind {
        val ext = target.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext == "pdf" -> Kind.PDF
            ext in IMAGES -> Kind.IMAGE
            else -> Kind.NOTE
        }
    }

    /** The embed a paragraph's whole text is, or null when it is anything else. */
    fun parse(text: String): Ref? {
        if (!text.startsWith("![[") || text.length < 6) return null
        val inner = EMBED_LINE.matchEntire(text.trim())?.groupValues?.get(1) ?: return null
        return parseTarget(inner)
    }

    /** `Note#A#B`, `Note#^id`, `scan.pdf#page=3`, with an `|alias` or size hint dropped. */
    fun parseTarget(inner: String): Ref? {
        val address = MarkdownLinks.wikiAddress(inner).trim()
        val target = address.substringBefore('#').trim()
        if (target.isEmpty()) return null
        val parts = address.substringAfter('#', "").split('#').map { it.trim() }.filter { it.isNotEmpty() }
        val last = parts.lastOrNull()
        return when {
            last == null -> Ref(target)
            last.startsWith("^") -> Ref(target, block = last.removePrefix("^").trim().ifEmpty { null })
            last.startsWith("page=") -> Ref(target, page = PageLink.parse(address)?.page ?: last.removePrefix("page=").trim().toIntOrNull()?.coerceAtLeast(1))
            else -> Ref(target, headings = parts)
        }
    }

    /** The source text of a paragraph that is an embed, written as it appears in the `.md` file. */
    fun raw(plain: String): String? = parse(plain)?.let { plain.trim() }

    /**
     * Whether an embed of [key] may be shown inside the notes of [trail] (the host note first). The note
     * is cut when it is already in the trail, or when following it would go more than [MAX_DEPTH] deep.
     * Notes are compared by file name, so `sub/note` and `note` count as the same note.
     */
    fun cut(trail: List<String>, key: String): Cut? = when {
        trail.any { it.substringAfterLast('/') == key.substringAfterLast('/') } -> Cut.CYCLE
        trail.size > MAX_DEPTH -> Cut.DEPTH
        else -> null
    }

    // --- sections ---

    private val HEADING = Regex("""^ {0,3}(#{1,6})[ \t]+(.*?)(?:[ \t]+#+)?[ \t]*$""")
    private val FENCE = Regex("""^ {0,3}(`{3,}|~{3,})""")
    private val BLOCK_ID = Regex("""(?:^|\s)\^([A-Za-z0-9-]+)\s*$""")

    private class Head(val line: Int, val level: Int, val text: String)

    private fun normal(text: String): String =
        text.replace(Regex("""[*_`~=]"""), "").replace(Regex("""\s+"""), " ").trim().lowercase(Locale.ROOT)

    private fun headings(lines: List<String>): List<Head> = buildList {
        var fence: String? = null
        for ((i, line) in lines.withIndex()) {
            val f = FENCE.find(line)?.groupValues?.get(1)
            val open = fence
            if (open != null) {
                // Only a bare run of the same mark, at least as long as the opening one, closes the fence.
                val rest = f?.let { line.substring(line.indexOf(it) + it.length) }
                if (f != null && f[0] == open[0] && f.length >= open.length && rest.isNullOrBlank()) fence = null
                continue
            }
            if (f != null) {
                // A backtick fence's info string holds no backtick; "```x```" on one line is inline code.
                val info = line.substring(line.indexOf(f) + f.length)
                if (f[0] == '`' && '`' in info) continue
                fence = f
                continue
            }
            HEADING.matchEntire(line)?.let { add(Head(i, it.groupValues[1].length, it.groupValues[2])) }
        }
    }

    /** The headings of [markdown], in order, for a picker: their text and level. */
    fun headingList(markdown: String): List<Pair<String, Int>> =
        headings(markdown.lines()).map { it.text.trim() to it.level }

    /**
     * The part of [markdown] (a note's body) that [ref] names: a heading down to the next heading of
     * the same or a higher level, a block, or all of it. Null when the heading or block is not there.
     */
    fun section(markdown: String, ref: Ref): String? {
        if (ref.whole) return markdown.trim('\n').ifBlank { null }
        val lines = markdown.lines()
        if (ref.block != null) return block(lines, ref.block)
        val found = headings(lines)
        var from = 0
        var level = 0
        var start: Head? = null
        for (name in ref.headings) {
            val want = normal(name)
            start = found.firstOrNull { it.line >= from && it.level > level && normal(it.text) == want } ?: return null
            from = start.line + 1
            level = start.level
        }
        val head = start ?: return null
        val end = found.firstOrNull { it.line > head.line && it.level <= head.level }?.line ?: lines.size
        return lines.subList(head.line, end).joinToString("\n").trimEnd()
    }

    private fun block(lines: List<String>, id: String): String? {
        val at = lines.indexOfFirst { BLOCK_ID.find(it)?.groupValues?.get(1) == id }
        if (at < 0) return null
        fun strip(line: String) = BLOCK_ID.replace(line, "").trimEnd()
        val alone = strip(lines[at]).isBlank()
        // A marker on a line of its own names the block just above it.
        val anchor = if (alone) (at - 1 downTo 0).firstOrNull { lines[it].isNotBlank() } ?: return null else at
        val body: List<String>
        if (!alone && isItem(lines[anchor])) {
            val indent = indentOf(lines[anchor])
            var end = anchor + 1
            while (end < lines.size && lines[end].isNotBlank() && indentOf(lines[end]) > indent) end++
            body = lines.subList(anchor, end)
        } else {
            var top = anchor
            while (top > 0 && lines[top - 1].isNotBlank()) top--
            var bottom = anchor
            if (!alone) while (bottom + 1 < lines.size && lines[bottom + 1].isNotBlank()) bottom++
            body = lines.subList(top, bottom + 1)
        }
        return body.map { strip(it) }.filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }
    }

    private fun isItem(line: String) = Regex("""^\s*(?:[-*+]|\d{1,9}[.)])\s""").containsMatchIn(line)
    private fun indentOf(line: String) = line.length - line.trimStart().length

    // --- writing out ---

    /**
     * [markdown] with every embed line replaced by the text it shows, for an export that has no way
     * to show an embed. [load] gives a note's body by name, or null when it cannot be read; [trail] is
     * the host note's key. An embed that is cut off, missing or a picture or PDF stays as a short mark.
     */
    fun expand(markdown: String, trail: List<String>, load: (Ref) -> String?): String {
        if ("![[" !in markdown) return markdown
        return markdown.lines().joinToString("\n") { line ->
            val ref = parse(line) ?: return@joinToString line
            if (ref.kind != Kind.NOTE) return@joinToString "*${ref.label}*"
            if (cut(trail, ref.noteKey) != null) return@joinToString "*${ref.label}*"
            val body = load(ref)?.let { section(it, ref) } ?: return@joinToString "*${ref.label}*"
            expand(body, trail + ref.noteKey, load)
        }
    }
}
