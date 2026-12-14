package com.xnotes.core.legal

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Which pages of a range a mark lands on, by their one-based number. */
enum class PageParity {
    ALL,
    ODD,
    EVEN;

    fun accepts(pageNumber: Int): Boolean = when (this) {
        ALL -> true
        ODD -> pageNumber % 2 == 1
        EVEN -> pageNumber % 2 == 0
    }
}

/** The pages a mark covers: an optional range, odd or even only, and optionally not the first page. */
data class PageSelection(
    /** Zero-based inclusive range, or null for the whole document. */
    val range: IntRange? = null,
    val parity: PageParity = PageParity.ALL,
    val skipFirst: Boolean = false,
) {
    /** The zero-based indices of the pages that are marked, in order. */
    fun pages(pageCount: Int): List<Int> {
        val span = range ?: 0 until pageCount
        return span.filter { it in 0 until pageCount && parity.accepts(it + 1) && !(skipFirst && it == 0) }
    }
}

/** What a header, footer or page-number template may refer to on one page. */
data class MarkContext(
    val pageNumber: Int,
    val pageCount: Int,
    val date: LocalDate,
    val fileName: String,
    val bates: String = "",
)

private val tokenPattern = Regex("""\{(page|pages|date|file|bates)\}""")

/** Replaces `{page}`, `{pages}`, `{date}`, `{file}` and `{bates}` in one pass; other braces stay as typed. */
fun expandMarkTokens(template: String, context: MarkContext): String =
    tokenPattern.replace(template) { match ->
        when (match.groupValues[1]) {
            "page" -> context.pageNumber.toString()
            "pages" -> context.pageCount.toString()
            "date" -> context.date.toString()
            "file" -> context.fileName
            else -> context.bates
        }
    }

/** The ways a page number can read. */
enum class PageNumberFormat {
    PLAIN,
    PAGE_N,
    PAGE_N_OF_M,
    DASHED,
    ROMAN_LOWER,
    ROMAN_UPPER;

    /** [number] as shown, out of [total] pages. Roman forms fall back to digits outside 1 to 3999. */
    fun format(number: Int, total: Int): String = when (this) {
        PLAIN -> number.toString()
        PAGE_N -> "Page $number"
        PAGE_N_OF_M -> "Page $number of $total"
        DASHED -> "-$number-"
        ROMAN_LOWER -> toRoman(number)?.lowercase() ?: number.toString()
        ROMAN_UPPER -> toRoman(number) ?: number.toString()
    }
}

/** Upper-case Roman numeral for 1 to 3999, else null. */
fun toRoman(number: Int): String? {
    if (number !in 1..3999) return null
    val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
    val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
    var rest = number
    return buildString {
        for (i in values.indices) while (rest >= values[i]) {
            append(symbols[i])
            rest -= values[i]
        }
    }
}

/** One slot of a header or footer: its [template] and where it sits. */
data class MarkSlot(val template: String, val anchor: StampAnchor)

/** A finished label for one page. */
data class PlacedMark(val pageIndex: Int, val text: String, val anchor: StampAnchor)

/**
 * Expands [slots] on every page [selection] covers. A page's `{page}` is [firstNumber] plus its
 * place in the file, so skipping the first page leaves the second as `firstNumber + 1`. `{bates}`
 * counts the marked pages from the first one. Slots that come out empty are dropped.
 */
fun planHeaderFooter(
    slots: List<MarkSlot>,
    selection: PageSelection,
    pageCount: Int,
    fileName: String,
    date: LocalDate,
    firstNumber: Int = 1,
    bates: BatesNumbering? = null,
): List<PlacedMark> {
    val marked = selection.pages(pageCount)
    return marked.flatMapIndexed { offset, index ->
        val context = MarkContext(
            pageNumber = firstNumber + index,
            pageCount = pageCount,
            date = date,
            fileName = fileName,
            bates = bates?.takeIf { it.covers(marked.size) }?.label(offset).orEmpty(),
        )
        slots.mapNotNull { slot ->
            expandMarkTokens(slot.template, context).trim().takeIf { it.isNotEmpty() }
                ?.let { PlacedMark(index, it, slot.anchor) }
        }
    }
}

/** Page numbers in [format] at [anchor], counting from [firstNumber] on the first page of the file. */
fun planPageNumbers(
    format: PageNumberFormat,
    anchor: StampAnchor,
    selection: PageSelection,
    pageCount: Int,
    firstNumber: Int = 1,
): List<PlacedMark> = selection.pages(pageCount).map { index ->
    PlacedMark(index, format.format(firstNumber + index, pageCount), anchor)
}

/** Bates labels on the same engine: one per marked page, counted from the first marked page. */
fun planBates(
    numbering: BatesNumbering,
    anchor: StampAnchor,
    selection: PageSelection,
    pageCount: Int,
): List<PlacedMark>? {
    val marked = selection.pages(pageCount)
    if (!numbering.covers(marked.size)) return null
    return marked.mapIndexed { offset, index -> PlacedMark(index, numbering.label(offset), anchor) }
}

/** The tilt of a diagonal watermark, in radians clockwise (negative reads from bottom left to top right). */
fun watermarkAngle(diagonal: Boolean): Double = if (diagonal) -Math.PI / 4 else 0.0

/** The scale at which a [width] by [height] mark turned by [angle] fills [share] of the page's shorter fit. */
fun watermarkScale(width: Double, height: Double, angle: Double, pageW: Double, pageH: Double, share: Double = 0.8): Double {
    if (width <= 0 || height <= 0) return 0.0
    val c = abs(cos(angle))
    val s = abs(sin(angle))
    val turnedW = width * c + height * s
    val turnedH = width * s + height * c
    return min(pageW * share / turnedW, pageH * share / turnedH)
}
