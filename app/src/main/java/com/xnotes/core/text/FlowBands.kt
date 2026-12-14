package com.xnotes.core.text

import com.xnotes.core.geometry.Rect

/** Indexes measured geometry once so a viewport can skip everything above and below it. */
internal class FlowBand<T>(
    entries: List<T>,
    private val top: (T) -> Double,
    private val bottom: (T) -> Double,
) {
    // Table cells are placed in column order, so their lines can overlap vertically.
    private val ordered = entries.sortedBy(top)
    private val bottomThrough = DoubleArray(ordered.size)
    init {
        var edge = Double.NEGATIVE_INFINITY
        for ((i, entry) in ordered.withIndex()) {
            edge = maxOf(edge, bottom(entry))
            bottomThrough[i] = edge
        }
    }

    fun visible(from: Double, to: Double): Sequence<T> = sequence {
        var low = 0
        var high = ordered.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (bottomThrough[mid] < from) low = mid + 1 else high = mid
        }
        for (i in low until ordered.size) {
            val entry = ordered[i]
            if (top(entry) > to) break
            if (bottom(entry) >= from) yield(entry)
        }
    }

    fun visible(region: Rect): Sequence<T> = visible(region.top, region.bottom)
}

internal class FlowPaintBands(page: PageFlow) {
    val lines = FlowBand(page.lines, PlacedLine::top, PlacedLine::bottom)
    val tables = FlowBand(page.tables, TableFrag::top, TableFrag::bottom)
    val callouts = FlowBand(page.callouts, CalloutTitle::top, CalloutTitle::bottom)

    data class Quote(val rect: Rect, val kind: CalloutKind?)

    val quotes = FlowBand(quoteBars(page), { it.rect.top }, { it.rect.bottom })
    val code = FlowBand(codeBlocks(page.lines), Rect::top, Rect::bottom)

    companion object {
        fun quoteBars(page: PageFlow): List<Quote> = buildList {
            val titles = page.callouts.associateBy { it.quoteId }
            val lines = page.lines
            var i = 0
            while (i < lines.size) {
                val line = lines[i++]
                if (line.quoteId < 0) continue
                val top = minOf(line.top, titles[line.quoteId]?.top ?: line.top)
                while (i < lines.size && lines[i].quoteId == line.quoteId) i++
                add(Quote(Rect(line.quoteBar, top, FlowPainter.QUOTE_BAR, lines[i - 1].bottom - top), line.callout))
            }
        }

        fun codeBlocks(lines: List<PlacedLine>): List<Rect> = buildList {
            var i = 0
            while (i < lines.size) {
                val line = lines[i++]
                if (!line.codeLine) continue
                var left = line.codeLeft
                var right = line.codeRight
                while (i < lines.size && lines[i].codeLine) {
                    left = minOf(left, lines[i].codeLeft)
                    right = maxOf(right, lines[i].codeRight)
                    i++
                }
                add(Rect(left, line.top, right - left, lines[i - 1].bottom - line.top))
            }
        }
    }
}
