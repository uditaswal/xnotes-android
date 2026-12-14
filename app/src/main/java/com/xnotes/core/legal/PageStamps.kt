package com.xnotes.core.legal

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import java.time.LocalDate

/** A stamp's alignment on the displayed page. */
enum class StampAnchor(private val horizontal: Double, private val vertical: Double) {
    TOP_LEFT(0.0, 0.0),
    TOP_CENTER(0.5, 0.0),
    TOP_RIGHT(1.0, 0.0),
    BOTTOM_LEFT(0.0, 1.0),
    BOTTOM_CENTER(0.5, 1.0),
    BOTTOM_RIGHT(1.0, 1.0);

    /** The translation that fits [stamp] on [page], or null when the stamp cannot fit. */
    fun place(page: Rect, stamp: Rect, margin: Double): Pt? {
        val freeX = page.w - stamp.w
        val freeY = page.h - stamp.h
        if (freeX < 0 || freeY < 0) return null
        val mx = margin.coerceIn(0.0, freeX / 2)
        val my = margin.coerceIn(0.0, freeY / 2)
        return Pt(
            page.left + mx + (freeX - 2 * mx) * horizontal - stamp.left,
            page.top + my + (freeY - 2 * my) * vertical - stamp.top,
        )
    }
}

/** One inclusive, one-based page range expressed as zero-based indices. */
fun parsePageRange(input: String, pageCount: Int): IntRange? {
    val parts = input.trim().split('-', '–', '—', limit = 3)
    if (parts.size > 2) return null
    val first = parts[0].trim().toIntOrNull() ?: return null
    val last = if (parts.size == 1) first else parts[1].trim().toIntOrNull() ?: return null
    if (first !in 1..pageCount || last !in first..pageCount) return null
    return first - 1..last - 1
}

/** Formats a Bates sequence without truncating numbers wider than [digits]. */
data class BatesNumbering(val prefix: String, val start: Long, val digits: Int) {
    init {
        require(start >= 0)
        require(digits in 1..18)
    }

    fun covers(count: Int): Boolean = count > 0 && start <= Long.MAX_VALUE - (count - 1)

    fun label(offset: Int): String {
        require(offset >= 0 && start <= Long.MAX_VALUE - offset)
        return prefix + (start + offset).toString().padStart(digits, '0')
    }
}

/** Multiple distinct ranges to export, with gaps allowed and output order preserved. */
fun parseSplitRanges(input: String, pageCount: Int): List<IntRange>? {
    val ranges = input.trim().split(',', '\n', '/').map { parsePageRange(it, pageCount) ?: return null }
    if (ranges.size < 2) return null
    if (ranges.sortedBy { it.first }.zipWithNext().any { (a, b) -> a.last >= b.first }) return null
    return ranges
}


/** A custom or preset stamp with an optional ISO date. */
fun pageStampText(text: String, date: LocalDate?): String =
    listOfNotNull(text.trim().takeIf { it.isNotEmpty() }, date?.toString()).joinToString(" ")
