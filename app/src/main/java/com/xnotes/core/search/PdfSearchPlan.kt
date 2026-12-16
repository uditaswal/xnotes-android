package com.xnotes.core.search

/** A PDF paragraph's text and engine index. Grouped paragraphs can share an index. */
data class PdfSearchParagraph(val index: Int, val text: String)

/** A paragraph to rewrite once, identified by its position in the input list. */
data class PdfSearchChange(val position: Int, val text: String, val count: Int)

/** The changes that can be mapped to source text and the number of unmappable matches. */
data class PdfSearchPlan(val changes: List<PdfSearchChange>, val skipped: Int)

/**
 * Maps PDFium's searchable text back to editing-engine paragraphs. A paragraph must have an
 * unambiguous position in the page text. Matches crossing paragraphs or part of a ligature are
 * skipped because rewriting them could change unrelated text.
 */
fun planPdfSearch(
    query: SearchQuery,
    replacement: String,
    page: SearchText,
    paragraphs: List<PdfSearchParagraph>,
    selectedStart: Int? = null,
    selectedEnd: Int? = null,
): PdfSearchPlan {
    val hits = page.find(query)
    val pieces = paragraphs.map { SearchText.of(it.text) }
    val joined = pieces.joinToString(" ") { it.text }
    val positions = IntArray(pieces.size) { -1 }
    if (joined == page.text) {
        var at = 0
        for (i in pieces.indices) {
            positions[i] = at
            at += pieces[i].length + 1
        }
    } else {
        for (i in pieces.indices) {
            val text = pieces[i].text
            if (text.isEmpty()) continue
            val at = page.text.indexOf(text)
            if (at >= 0 && page.text.indexOf(text, at + 1) < 0) positions[i] = at
        }
        // Two identical paragraphs can both point to the same occurrence.
        val found = positions.copyOf()
        for (i in positions.indices) {
            val at = found[i]
            if (at >= 0 && found.indices.any { j -> j != i && found[j] == at }) positions[i] = -1
        }
    }
    data class Range(val start: Int, val end: Int)
    val ranges = Array(paragraphs.size) { ArrayList<Range>() }
    var skipped = 0
    for (h in hits.indices step 2) {
        val start = hits[h]
        val end = hits[h + 1]
        if (selectedStart != null && (start != selectedStart || end != selectedEnd)) continue
        val owners = positions.indices.filter { i ->
            positions[i] >= 0 && start >= positions[i] && end <= positions[i] + pieces[i].length
        }
        if (owners.size != 1) {
            skipped++
            continue
        }
        val i = owners.single()
        val localStart = start - positions[i]
        val localEnd = end - positions[i]
        val piece = pieces[i]
        val a = piece.sourceStart(localStart)
        val b = piece.sourceEnd(localEnd)
        val raw = paragraphs[i].text
        if (SearchText.of(raw.substring(a, b)).text != piece.text.substring(localStart, localEnd) ||
            ranges[i].any { a < it.end && b > it.start }
        ) {
            skipped++
            continue
        }
        ranges[i] += Range(a, b)
    }
    val changes = paragraphs.indices.mapNotNull { i ->
        if (ranges[i].isEmpty()) return@mapNotNull null
        val text = StringBuilder(paragraphs[i].text)
        for (r in ranges[i].sortedByDescending { it.start }) text.replace(r.start, r.end, replacement)
        if (text.toString() == paragraphs[i].text) return@mapNotNull null
        PdfSearchChange(i, text.toString(), ranges[i].size)
    }
    return PdfSearchPlan(changes, skipped)
}
