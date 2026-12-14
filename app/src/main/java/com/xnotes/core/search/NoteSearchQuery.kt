package com.xnotes.core.search

/**
 * Turns what the user types into a safe SQLite FTS match expression.
 *
 * Raw input can hold quotes, minus signs, colons and the words AND/OR/NOT, any of which FTS reads
 * as syntax and may reject. Each word is quoted and the last one gets a prefix star, so results
 * appear while typing. Quoted phrases stay phrases. Returns null when nothing searchable remains.
 */
object NoteSearchQuery {
    fun toMatch(input: String): String? {
        val parts = ArrayList<String>()
        val phrase = Regex("\"([^\"]+)\"|(\\S+)")
        for (m in phrase.findAll(input)) {
            val quoted = m.groupValues[1]
            val raw = quoted.ifEmpty { m.groupValues[2] }
            val words = raw.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            parts.add(if (quoted.isNotEmpty() && words.size > 1) "\"" + words.joinToString(" ") + "\"" else words.joinToString(" ") { "\"$it\"" })
        }
        if (parts.isEmpty()) return null
        val last = parts.last()
        // Prefix-match only a plain trailing word, not a quoted phrase.
        parts[parts.lastIndex] = if (last.count { it == '"' } == 2) last + "*" else last
        return parts.joinToString(" ")
    }
}
