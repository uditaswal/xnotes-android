package com.xnotes.core.pdf

/**
 * Separates a selection in one column when PDFium interleaves the columns' lines.
 * A gutter must be clear throughout the selected height and visible on multiple rows.
 */
internal object PdfSelectionColumns {
    internal data class Glyph(val index: Int, val l: Float, val t: Float, val r: Float, val b: Float) {
        val middle get() = (t + b) / 2
        val height get() = b - t
    }

    private class Row(val first: Glyph) {
        val glyphs = arrayListOf(first)
        fun accepts(g: Glyph) = kotlin.math.abs(g.middle - first.middle) <= minOf(g.height, first.height) * 0.45f
    }

    /** The page's horizontal glyphs in vertical order, shared across a drag's updates. */
    fun glyphs(text: PageText): List<Glyph> = (0 until text.length).asSequence()
        .filter { text.hasBox(it) && !text.isGenerated(it) && text.quarter(it) == 0 &&
            !Character.isWhitespace(text.codepoint(it)) && !Character.isSpaceChar(text.codepoint(it)) }
        .map { Glyph(it, text.left(it), text.top(it), text.right(it), text.bottom(it)) }
        .sortedBy { it.middle }.toList()

    /** Returns null when the layout does not establish a safe, single-column selection. */
    fun parts(text: PageText, range: IntRange): List<IntRange>? {
        if (range.isEmpty()) return null
        fun visible(i: Int) = text.hasBox(i) && !text.isGenerated(i) &&
            !Character.isWhitespace(text.codepoint(i)) && !Character.isSpaceChar(text.codepoint(i))
        val first = range.firstOrNull { visible(it) } ?: return null
        val last = range.lastOrNull { visible(it) } ?: return null
        if (first == last || text.readingQuarter(first) != 0 || text.readingQuarter(last) != 0) return null
        val top = minOf(text.top(first), text.top(last))
        val bottom = maxOf(text.bottom(first), text.bottom(last))
        if (bottom - top < 1.8f * minOf(text.lineHeight(first), text.lineHeight(last))) return null
        val glyphs = text.selectionGlyphs.filter { it.middle >= top && it.middle <= bottom }
        val rows = ArrayList<Row>()
        for (g in glyphs) {
            val row = rows.lastOrNull()
            if (row != null && row.accepts(g)) row.glyphs += g else rows += Row(g)
        }
        if (rows.size < 2) return null

        // Find gaps wide enough to be a column gutter in each physical row.
        val gaps = ArrayList<Triple<Int, Float, Float>>()
        for ((rowIndex, row) in rows.withIndex()) {
            val sorted = row.glyphs.sortedBy { it.l }
            var right = sorted.first().r
            val minGap = maxOf(24f, 3f * row.first.height)
            for (g in sorted.drop(1)) {
                if (g.l - right >= minGap) gaps += Triple(rowIndex, right, g.l)
                right = maxOf(right, g.r)
            }
        }
        val cut = gaps.asSequence().map { (_, l, r) -> (l + r) / 2 }.firstOrNull { x ->
            val sameSide = (text.right(first) <= x && text.right(last) <= x) ||
                (text.left(first) >= x && text.left(last) >= x)
            sameSide && glyphs.none { it.l < x && it.r > x } &&
                gaps.filter { (_, l, r) -> l <= x && x <= r }.map { it.first }.distinct().size >= 2
        } ?: return null
        val left = text.right(first) <= cut
        fun inColumn(i: Int) = if (left) text.right(i) <= cut else text.left(i) >= cut
        if (range.none { visible(it) && !inColumn(it) }) return null

        // Keep the original character indices within each selected physical line. Generated
        // spaces between its glyphs remain included, while the other column's text is omitted.
        val parts = ArrayList<IntRange>()
        for (row in rows) {
            val indices = row.glyphs.asSequence().map { it.index }.filter { it in range && inColumn(it) }.sorted().toList()
            if (indices.isNotEmpty()) {
                val part = indices.first()..indices.last()
                if (part.any { visible(it) && !inColumn(it) }) return null
                parts += part
            }
        }
        return parts.takeIf { it.size >= 2 }
    }
}
