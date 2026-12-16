package com.xnotes.core.sheet

import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchText

/** A match in the original cell input. Offsets are UTF-16 indexes into that input. */
data class SheetMatch(
    val sheet: Int,
    val address: CellAddress,
    val start: Int,
    val end: Int,
    val replaceable: Boolean,
)

data class SheetReplacement(
    val cells: Map<Int, Map<CellAddress, SheetCell>>,
    val replaced: Int,
    val skipped: Int,
)

/** Finds cell inputs in sheet and row order. Formula results are never used as input. */
object SheetFind {
    private fun source(cell: SheetCell): String? = when (val value = cell.value) {
        is CellValue.Text -> value.text
        null -> null
        else -> value.display()
    }

    fun matches(
        book: SheetBook, query: SearchQuery, sheet: Int?, checkCancelled: () -> Unit = {},
    ): List<SheetMatch> {
        if (query.isEmpty) return emptyList()
        val indices = if (sheet == null) book.sheets.indices else sheet..sheet
        return buildList {
            for (index in indices) for ((address, cell) in book.sheets[index].cells()) {
                checkCancelled()
                val input = source(cell) ?: continue
                val text = SearchText.of(input)
                val found = text.find(query)
                var previousEnd = -1
                for (i in found.indices step 2) {
                    val start = text.sourceStart(found[i])
                    val end = text.sourceEnd(found[i + 1])
                    // A compatibility character can expand into several search characters.
                    if (start < previousEnd) continue
                    // Replacing part of an expanded character would also remove its other letters.
                    val complete = SearchText.of(input.substring(start, end)).text == text.text.substring(found[i], found[i + 1])
                    val editable = cell.value !is CellValue.Formula && cell.value !is CellValue.Error
                    add(SheetMatch(index, address, start, end, editable && complete))
                    previousEnd = end
                }
            }
        }
    }

    /** Plans changes without mutating the book. [only] selects one occurrence, or null selects all. */
    fun replacement(
        book: SheetBook,
        query: SearchQuery,
        sheet: Int?,
        replacement: String,
        only: SheetMatch? = null,
    ): SheetReplacement {
        val found = matches(book, query, sheet).filter { only == null || it == only }
        val skipped = found.count { !it.replaceable }
        var replaced = 0
        val changes = mutableMapOf<Int, MutableMap<CellAddress, SheetCell>>()
        for ((location, matches) in found.filter { it.replaceable }.groupBy { it.sheet to it.address }) {
            val (index, address) = location
            val cell = book.sheets[index][address] ?: continue
            val input = source(cell) ?: continue
            val next = StringBuilder(input)
            for (match in matches.asReversed()) next.replace(match.start, match.end, replacement)
            val result = next.toString()
            if (result == input) continue
            // Text stays literal even when the replacement starts with '=' or looks numeric.
            val value = if (result.isEmpty()) null
                else if (cell.value is CellValue.Text) CellValue.Text(result) else CellValue.infer(result)
            changes.getOrPut(index) { mutableMapOf() }[address] = cell.copy(value = value)
            replaced += matches.size
        }
        return SheetReplacement(changes, replaced, skipped)
    }
}
