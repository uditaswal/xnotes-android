package com.xnotes.core.md

/** Addresses carried by the existing flow link style and interpreted inside a Markdown note. */
object MarkdownLinks {
    private const val WIKI = "xnotes-wiki:"
    private const val IMAGE = "xnotes-image:"
    private const val RELATIVE = "xnotes-relative:"

    fun wiki(source: String) = WIKI + source
    fun image(destination: String) = IMAGE + destination
    fun relative(destination: String) = RELATIVE + destination

    fun wikiSource(link: String?) = link?.takeIf { it.startsWith(WIKI) }?.removePrefix(WIKI)
    fun imageDestination(link: String?) = link?.takeIf { it.startsWith(IMAGE) }?.removePrefix(IMAGE)
    fun relativeDestination(link: String?) = link?.takeIf { it.startsWith(RELATIVE) }?.removePrefix(RELATIVE)

    fun wikiAddress(source: String): String = source.substringBefore('|')
    fun wikiLabel(source: String): String = source.substringAfter('|', wikiAddress(source)).ifEmpty { wikiAddress(source) }

    /** The wikilink just completed at the caret, within one line of prose. */
    fun endingAt(text: String, end: Int): MatchResult? =
        WIKI_TOKEN.find(text.substring(0, end))?.takeIf { wikiAddress(it.groupValues[1]).isNotBlank() }

    private val WIKI_TOKEN = Regex("""(?<![\\!])\[\[([^\[\]\r\n]{1,512})]]$""")
}
