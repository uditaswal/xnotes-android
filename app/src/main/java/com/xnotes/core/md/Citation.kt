package com.xnotes.core.md

/**
 * The text a quote from a PDF becomes in a typed note: a Markdown block quote closed by a citation
 * that links back to the page, `— [[file.pdf#page=12|p. 12]]`. The link itself is [PageLink]'s, so
 * a tap on it opens the PDF the same way a link written by hand does.
 */
object Citation {
    /** How much of a pinpoint the citation's shown text carries; the link target is the same in all. */
    enum class Pinpoint {
        /** No label: the link shows its address. */
        NONE,

        /** `p. 12`. */
        PAGE,

        /** `p. 12, para 4`; falls back to [PAGE] where the page text has no paragraph breaks to count. */
        PAGE_PARA,
    }

    /** Selected PDF text as one line of prose: hyphenated line breaks mended, other breaks and runs of space made single spaces. */
    fun tidy(raw: String): String = raw
        .replace(Regex("""(\p{L})-\s*\n\s*(\p{Ll})"""), "$1$2")
        .replace(Regex("""\s+"""), " ")
        .trim()

    /**
     * The number of the paragraph that starts at [offset] in [pageText], counting from 1, where a blank
     * line ends a paragraph; null when the page has no blank line, so there are no paragraphs to count.
     */
    fun paragraphAt(pageText: String, offset: Int): Int? {
        val breaks = Regex("""\n[ \t]*\n""")
        if (!breaks.containsMatchIn(pageText)) return null
        val before = pageText.substring(0, offset.coerceIn(0, pageText.length))
        return breaks.findAll(before).count() + 1
    }

    /** The text the citation link shows for [page] (1-based) in [style], or null for none. */
    fun label(page: Int, paragraph: Int?, style: Pinpoint): String? = when (style) {
        Pinpoint.NONE -> null
        Pinpoint.PAGE -> "p. $page"
        Pinpoint.PAGE_PARA -> if (paragraph == null) "p. $page" else "p. $page, para $paragraph"
    }

    /** The citation alone: `— [[file.pdf#page=12|p. 12, para 4]]`. */
    fun citation(target: String, page: Int, paragraph: Int? = null, style: Pinpoint = Pinpoint.PAGE, mark: String? = null): String =
        "— " + PageLink.link(target, page, mark, label(page, paragraph, style))

    /** [quote] as a block quote closed by its citation, with a blank line after it. */
    fun quoteBlock(
        quote: String,
        target: String,
        page: Int,
        paragraph: Int? = null,
        style: Pinpoint = Pinpoint.PAGE,
        mark: String? = null,
    ): String {
        // Quoted words stay words: a `[[` or `]]` would start or end a link, and a leading `#`, `>`,
        // list marker or numbered item would turn the quote into a heading or a list.
        val body = tidy(quote)
            .replace("[[", "\\[\\[").replace("]]", "\\]\\]")
            .replace(Regex("""^([#>+*-]|\d+[.)])"""), "\\\\$1")
        return "> $body\n>\n> " + citation(target, page, paragraph, style, mark) + "\n\n"
    }

    /** A picture of a region of a page ([imagePath] is the note's attachment), with the same citation under it. */
    fun imageBlock(
        imagePath: String,
        target: String,
        page: Int,
        style: Pinpoint = Pinpoint.PAGE,
        mark: String? = null,
    ): String = "![${PageLink.address(target, page, mark)}]($imagePath)\n\n" + citation(target, page, null, style, mark) + "\n\n"

    /** The page link inside [address] (what lies in `[[ ]]`), shared with the editor's link following. */
    fun parsePage(address: String): PageLink.Ref? = PageLink.parse(address)
}
