package com.xnotes.core.search

import java.text.Normalizer
import java.util.Locale

/** Quotes words for SQLite FTS and prefix-matches the last unquoted term. */
object NoteSearchQuery {
    private val terms = Regex("\"([^\"]+)\"|(\\S+)")
    private val words = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}]*")

    fun toMatch(input: String): String? {
        val normalized = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        val parts = terms.findAll(normalized).flatMap { match ->
            val phrase = match.groupValues[1]
            val tokens = words.findAll(phrase.ifEmpty { match.groupValues[2] }).map { it.value }.toList()
            if (phrase.isEmpty()) tokens.asSequence().map { it to false }
            else if (tokens.isEmpty()) emptySequence()
            else sequenceOf(tokens.joinToString(" ") to true)
        }.toList()
        if (parts.isEmpty()) return null
        return parts.mapIndexed { index, (term, quoted) ->
            val prefix = if (!quoted && index == parts.lastIndex) "*" else ""
            "\"$term$prefix\""
        }.joinToString(" ")
    }
}
