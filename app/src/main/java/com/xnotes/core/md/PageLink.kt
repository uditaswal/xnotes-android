package com.xnotes.core.md

/**
 * A wikilink that points into a document by page: `[[scan.pdf#page=12]]`, optionally with the mark
 * on that page, `[[scan.pdf#page=12&mark=ab12|p. 12]]`. This file only reads and writes the text;
 * opening the file and moving to the page is the editor's job. Pages count from 1, as in Obsidian.
 */
object PageLink {
    /** [target] is the file as written (its extension kept), [page] is 1-based, [mark] the id of one mark on it. */
    data class Ref(val target: String, val page: Int, val mark: String? = null) {
        /** The text between the brackets, without an alias: `scan.pdf#page=12&mark=ab12`. */
        val address: String get() = address(target, page, mark)

        /** The page as a 0-based index. */
        val pageIndex: Int get() = page - 1
    }

    private val MARK = Regex("""[A-Za-z0-9_.-]+""")

    /** The address of [page] (1-based) of [target], with [mark] when it names one. */
    fun address(target: String, page: Int, mark: String? = null): String {
        val clean = target.replace(Regex("""[\[\]|#\r\n]"""), "_")
        return buildString {
            append(clean).append("#page=").append(page.coerceAtLeast(1))
            if (mark != null) append("&mark=").append(safeMark(mark))
        }
    }

    /** A whole wikilink to a page, with [label] shown instead of the address when given. */
    fun link(target: String, page: Int, mark: String? = null, label: String? = null): String {
        val shown = label?.replace(Regex("""[\[\]|\r\n]"""), " ")?.trim()?.takeIf { it.isNotEmpty() }
        return "[[" + address(target, page, mark) + (if (shown != null) "|$shown" else "") + "]]"
    }

    /** A mark id kept to the characters an address can carry. */
    fun safeMark(id: String): String = id.replace(Regex("""[^A-Za-z0-9_.-]"""), "_").ifEmpty { "_" }

    /**
     * The page link in [address] (the inside of `[[ ]]`, with or without an `|alias`), or null when
     * it is not one: no file name, no `page=` part, or a page that is not a number from 1 up.
     */
    fun parse(address: String): Ref? {
        val bare = MarkdownLinks.wikiAddress(address).trim()
        val hash = bare.indexOf('#')
        if (hash <= 0) return null
        val target = bare.substring(0, hash).trim()
        if (target.isEmpty()) return null
        var page: Int? = null
        var mark: String? = null
        for (part in bare.substring(hash + 1).split('#', '&')) {
            val key = part.substringBefore('=', "").trim().lowercase()
            val value = part.substringAfter('=', "").trim()
            when (key) {
                "page" -> page = value.toIntOrNull()?.takeIf { it >= 1 }
                "mark" -> mark = value.takeIf { MARK.matches(it) }
            }
        }
        return page?.let { Ref(target, it, mark) }
    }
}
