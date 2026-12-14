package com.xnotes.core.md

import com.xnotes.core.model.Rgba

/**
 * The icon and cover of a typed note, kept in its frontmatter under `xnotes:` as `icon` and `cover`
 * so other editors ignore them and the file stays portable. The icon is an emoji or a short symbol.
 * The cover is a colour (`#rrggbb`, or `#aarrggbb` as the note colour is written) or an image path relative to the note, which
 * points into `attachments/`.
 */
data class NoteAppearance(val icon: String? = null, val cover: String? = null) {
    val isPlain: Boolean get() = icon == null && cover == null

    /** The cover as a colour, or null when it is an image or none. */
    val coverColour: Rgba? get() = cover?.takeIf { it.startsWith("#") }?.let { Rgba.fromHex(it) }

    /** The cover's image path, or null when it is a colour or none. */
    val coverImage: String? get() = cover?.takeIf { !it.startsWith("#") }

    companion object {
        const val ICON_KEY = "icon"
        const val COVER_KEY = "cover"
        private const val MAX_ICON_CHARS = 16
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")
        private val COLOUR = Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")

        /** What [source]'s frontmatter holds; unreadable or unsafe values count as unset. */
        fun of(source: MarkdownSource?): NoteAppearance = NoteAppearance(
            cleanIcon(source?.setting(ICON_KEY)),
            cleanCover(source?.setting(COVER_KEY)),
        )

        /** [raw] as an icon: trimmed, one line and short; null when empty, `null` or too long. */
        fun cleanIcon(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || text == "null" || text.length > MAX_ICON_CHARS) return null
            if (text.any { it.isISOControl() || it == '"' || it == '\\' }) return null
            return text
        }

        /**
         * [raw] as a cover: a colour, or a relative image path that stays inside the notes folder and
         * names a picture. Absolute paths, `..`, backslashes and other file types are refused.
         */
        fun cleanCover(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || text == "null") return null
            if (COLOUR.matches(text)) return text.lowercase()
            if (text.startsWith("/") || text.contains('\\') || text.contains('"') || text.any { it.isISOControl() }) return null
            val parts = text.split('/')
            if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
            if (text.substringAfterLast('.', "").lowercase() !in IMAGE_EXTENSIONS) return null
            return text
        }

        /** The frontmatter value that stores [icon]; `null` clears it. */
        fun iconValue(icon: String?): String = cleanIcon(icon)?.let { MarkdownSource.quoted(it) } ?: "null"

        /** The frontmatter value that stores [cover]; `null` clears it. */
        fun coverValue(cover: String?): String = cleanCover(cover)?.let { MarkdownSource.quoted(it) } ?: "null"
    }
}
