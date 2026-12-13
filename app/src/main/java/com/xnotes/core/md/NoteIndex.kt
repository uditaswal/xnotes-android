package com.xnotes.core.md

import com.xnotes.core.util.DocumentKind

/** Resolves Obsidian note names against paths relative to the chosen library. */
object NoteIndex {
    data class Note(val uri: String, val path: String) {
        val title: String get() = DocumentKind.stripSuffix(path.substringAfterLast('/'))
    }

    fun targets(source: MarkdownSource): Set<String> = buildSet {
        for (paragraph in source.flow().paragraphs) {
            for (run in paragraph.runs) {
                val target = MarkdownLinks.wikiSource(run.style.link) ?: continue
                val address = MarkdownLinks.wikiAddress(target)
                if (address.length <= 512) add(address)
                if (size >= 256) return@buildSet
            }
        }
    }

    fun resolve(notes: Collection<Note>, origin: Note, address: String): Note? =
        Resolver(notes).resolve(origin, address)

    /** Resolves many links without rescanning the library for each target. */
    class Resolver(notes: Collection<Note>) {
        private val byPath = notes.associateBy { stem(it.path).lowercase() }
        private val byName = notes.sortedWith(compareBy({ it.path.length }, { it.path }))
            .groupBy { it.title.lowercase() }.mapValues { (_, matches) -> matches.first() }

        fun resolve(origin: Note, address: String): Note? {
            val reference = stem(address.substringBefore('#').trim())
            if (reference.isEmpty()) return origin
            val directory = origin.path.substringBeforeLast('/', "")
            val relative = if (directory.isEmpty()) reference else "$directory/$reference"
            return normalize(relative)?.let { byPath[it.lowercase()] }
                ?: normalize(reference.trimStart('/'))?.let { byPath[it.lowercase()] }
                ?: if ('/' !in reference) byName[reference.lowercase()] else null
        }
    }

    private fun stem(path: String): String =
        if (DocumentKind.ofName(path) == DocumentKind.MARKDOWN) path.dropLast(DocumentKind.MARKDOWN.suffix.length) else path

    private fun normalize(path: String): String? {
        val segments = mutableListOf<String>()
        for (segment in path.split('/')) when (segment) {
            "", "." -> Unit
            ".." -> if (segments.isEmpty()) return null else segments.removeAt(segments.lastIndex)
            else -> segments.add(segment)
        }
        return segments.joinToString("/")
    }
}
