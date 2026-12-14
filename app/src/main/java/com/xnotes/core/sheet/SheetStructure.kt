package com.xnotes.core.sheet

/** Row and column edits on a workbook: they move cells and keep every formula pointing at the same data. */
enum class SheetAxis { ROW, COLUMN }

/** Inserts [count] empty rows or columns before index [at] on sheet [sheet]. */
fun SheetBook.insert(sheet: Int, axis: SheetAxis, at: Int, count: Int = 1) {
    require(count > 0 && at >= 0)
    restructure(sheet, axis, at, count)
}

/** Deletes [count] rows or columns starting at [at]; formulas that pointed into them show `#REF!`. */
fun SheetBook.delete(sheet: Int, axis: SheetAxis, at: Int, count: Int = 1) {
    require(count > 0 && at >= 0)
    restructure(sheet, axis, at, -count)
}

private fun SheetBook.restructure(index: Int, axis: SheetAxis, at: Int, delta: Int) {
    val target = sheets[index]
    val rows = axis == SheetAxis.ROW
    val limit = if (rows) CellAddress.ROWS else CellAddress.COLUMNS
    fun move(line: Int): Int? = when {
        delta > 0 -> if (line >= at) line + delta else line
        line < at -> line
        line < at - delta -> null
        else -> line + delta
    }
    val moved = buildList {
        for ((address, cell) in target.cells()) {
            val next = move(if (rows) address.row else address.column)?.takeIf { it < limit } ?: continue
            add((if (rows) CellAddress(next, address.column) else CellAddress(address.row, next)) to cell)
        }
    }
    val widths = if (rows) target.columnWidths else buildMap {
        for ((column, width) in target.columnWidths) move(column)?.takeIf { it < limit }?.let { put(it, width) }
    }
    val frozen = if (!rows) target.frozenRows else when {
        delta > 0 -> if (at < target.frozenRows) target.frozenRows + delta else target.frozenRows
        else -> target.frozenRows - (minOf(target.frozenRows, at - delta) - minOf(target.frozenRows, at))
    }
    for ((i, sheet) in sheets.withIndex()) {
        val cells = if (i == index) moved else sheet.cells().toList()
        val rewritten = cells.map { (address, cell) ->
            val formula = cell.value as? CellValue.Formula ?: return@map address to cell
            val text = SheetFormulaParser.shift(formula.expression, sheet.name, target.name, rows, at, delta)
            address to if (text == formula.expression) cell else cell.copy(value = CellValue.Formula(text))
        }
        if (i == index) sheet.replace(rewritten, widths, frozen) else sheet.replace(rewritten)
    }
}

/**
 * Sorts the rows under the frozen header rows by the value in [column]. Numbers come before text,
 * then logical values and errors; blank cells always stay last. Formulas move as a copy would, so
 * relative references keep their meaning. Returns false when the order did not change.
 */
fun SheetBook.sortRows(sheet: Int, column: Int, ascending: Boolean): Boolean {
    val target = sheets[sheet]
    val first = target.frozenRows
    val last = target.rowCount - 1
    if (last <= first) return false
    val byRow = target.cells().groupBy({ it.first.row }, { it.first.column to it.second })
    class Line(val row: Int, val key: CellValue?)
    val lines = (first..last).map { row -> Line(row, formulas.value(sheet, CellAddress(row, column))) }
    fun rank(value: CellValue?) = when (value) {
        is CellValue.Number -> 0
        is CellValue.Text -> 1
        is CellValue.Bool -> 2
        is CellValue.Error -> 3
        else -> 4
    }
    val order = Comparator<Line> { a, b ->
        val ra = rank(a.key)
        val rb = rank(b.key)
        if (ra != rb) return@Comparator ra.compareTo(rb)
        val inner = when (val x = a.key) {
            is CellValue.Number -> x.number.compareTo((b.key as CellValue.Number).number)
            is CellValue.Text -> x.text.compareTo((b.key as CellValue.Text).text, ignoreCase = true)
            is CellValue.Bool -> x.boolean.compareTo((b.key as CellValue.Bool).boolean)
            is CellValue.Error -> x.label.compareTo((b.key as CellValue.Error).label)
            else -> 0
        }
        if (ra == 4 || ascending) inner else -inner
    }
    val sorted = lines.sortedWith(order)
    if (sorted.map { it.row } == lines.map { it.row }) return false
    val cells = buildList {
        for ((row, cell) in target.cells()) if (row.row < first) add(row to cell)
        for ((offset, line) in sorted.withIndex()) {
            val to = first + offset
            for ((col, cell) in byRow[line.row].orEmpty()) {
                val from = CellAddress(line.row, col)
                val at = CellAddress(to, col)
                add(at to cell.filledFrom(from, at))
            }
        }
    }
    target.replace(cells)
    return true
}
