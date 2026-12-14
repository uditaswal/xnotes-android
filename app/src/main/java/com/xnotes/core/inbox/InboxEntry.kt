package com.xnotes.core.inbox

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Markdown that something shared from another app becomes. Entries are plain text, so
 * `Inbox.md` stays a note any editor opens, and a link stays a link: nothing is fetched.
 */
object InboxEntry {
    /** The note that collects shared text, links and pictures. */
    const val FILE = "Inbox.md"

    /** The heading a new inbox starts with. */
    const val HEADER = "# Inbox"

    private val stampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** The heading time of an entry made at [millis], as `2026-12-15 14:30`. */
    fun stamp(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        stampFormat.format(Instant.ofEpochMilli(millis).atZone(zone))

    /**
     * One entry: a `###` heading with [stamp] (left out when null, for a note of its own), then the
     * [comment], the shared [text] and each of [embeds] (ready Markdown such as `![](attachments/a.png)`),
     * separated by blank lines. Blank parts are skipped. Ends with a single newline.
     */
    fun format(stamp: String?, text: String?, comment: String?, embeds: List<String> = emptyList()): String {
        val parts = buildList {
            if (stamp != null) add("### $stamp")
            comment?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            text?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            embeds.map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { add(it.joinToString("\n")) }
        }
        return parts.joinToString("\n\n") + "\n"
    }

    /**
     * The text to write after what a note already holds, so an inbox grows by appending and its
     * earlier text is never rewritten. An empty or missing note starts with the [HEADER] when
     * [header] is set; one that has text gets only a blank line (as many as it lacks) and [entry],
     * so the header never repeats.
     */
    fun addition(existing: String?, entry: String, header: Boolean = true): String {
        if (existing.isNullOrBlank()) return if (header) "$HEADER\n\n$entry" else entry
        val gap = when {
            existing.endsWith("\n\n") -> ""
            existing.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        return gap + entry
    }

    /** The whole text after [addition]: [existing] followed by [entry], with the header only on a new inbox. */
    fun append(existing: String?, entry: String, header: Boolean = true): String =
        if (existing.isNullOrBlank()) addition(existing, entry, header) else existing + addition(existing, entry, header)

    /** Whether the text is one web link, which the entry then keeps as a bare line. */
    fun isLink(text: String): Boolean = text.trim().let { it.isNotEmpty() && !it.any(Char::isWhitespace) && LINK.matches(it) }

    /** A note title from the shared [text]: its first line without Markdown marks, at most [max] characters. */
    fun title(text: String?, fallback: String, max: Int = 48): String {
        val line = text.orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            .replace(Regex("^(https?://)"), "")
            .map { if (it in "/\\:*?\"<>|#[]\u0000") ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim('.', ' ').take(max).trim()
        return line.ifEmpty { fallback }
    }

    private val LINK = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
}
