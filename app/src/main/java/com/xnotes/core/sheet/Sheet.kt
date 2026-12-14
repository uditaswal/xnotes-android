package com.xnotes.core.sheet

import java.util.TreeMap

data class CellAddress(val row: Int, val column: Int) {
    init { require(row in 0 until ROWS && column in 0 until COLUMNS) }

    override fun toString() = columnName(column) + (row + 1)

    companion object {
        const val ROWS = 1_048_576
        const val COLUMNS = 16_384
        private val reference = Regex("""\$?([A-Za-z]{1,3})\$?([1-9][0-9]{0,6})""")

        fun parse(text: String): CellAddress? {
            val (letters, digits) = reference.matchEntire(text)?.destructured ?: return null
            val row = digits.toInt() - 1
            val column = letters.uppercase().fold(0) { value, char -> value * 26 + (char - 'A') + 1 } - 1
            return if (row < ROWS && column < COLUMNS) CellAddress(row, column) else null
        }

        fun columnName(column: Int): String = buildString {
            var index = column + 1
            while (index > 0) {
                index--
                append('A' + index % 26)
                index /= 26
            }
            reverse()
        }
    }
}

sealed interface CellValue {
    data class Text(val text: String) : CellValue
    data class Number(val number: Double) : CellValue {
        init { require(number.isFinite()) }
    }
    data class Bool(val boolean: Boolean) : CellValue
    /** The expression without its leading equals sign. */
    data class Formula(val expression: String) : CellValue
    enum class Error(val label: String) : CellValue {
        DIV_ZERO("#DIV/0!"), REF("#REF!"), CYCLE("#CYCLE!"), VALUE("#VALUE!"),
        NAME("#NAME?"), NUM("#NUM!"), NA("#N/A"), NULL("#NULL!")
    }

    fun display(): String = when (this) {
        is Text -> text
        is Number -> number.toString().removeSuffix(".0")
        is Bool -> if (boolean) "TRUE" else "FALSE"
        is Formula -> "=$expression"
        is Error -> label
    }

    companion object {
        fun input(text: String): CellValue? = when {
            text.isEmpty() -> null
            text.startsWith('=') -> Formula(text.drop(1))
            text.startsWith('\'') -> Text(text.drop(1))
            else -> infer(text)
        }

        fun infer(text: String): CellValue = when {
            text.equals("true", true) -> Bool(true)
            text.equals("false", true) -> Bool(false)
            else -> text.toDoubleOrNull()?.takeIf(Double::isFinite)?.let(::Number) ?: Text(text)
        }
    }
}

enum class CellAlignment { AUTO, LEFT, CENTER, RIGHT }
enum class CellNumberFormat { GENERAL, DECIMAL, PERCENT, DATE }

data class CellFormat(
    val bold: Boolean = false,
    val number: CellNumberFormat = CellNumberFormat.GENERAL,
    val alignment: CellAlignment = CellAlignment.AUTO,
)

data class SheetCell(val value: CellValue?, val format: CellFormat = CellFormat()) {
    fun inputText(): String = when (value) {
        is CellValue.Text -> if (CellValue.input(value.text) == value) value.text else "'${value.text}"
        else -> value?.display().orEmpty()
    }
}

/** Stores occupied cells in row order, so range reads visit only populated coordinates. */
class Sheet(val name: String) {
    private val rows = TreeMap<Int, TreeMap<Int, SheetCell>>()
    private val widths = sortedMapOf<Int, Double>()
    var cellCount: Int = 0
        private set
    val rowCount: Int get() = if (rows.isEmpty()) 0 else rows.lastKey() + 1
    val columnWidths: Map<Int, Double> get() = widths.toMap()
    /** How many rows at the top stay in view while the rest scroll, such as a header row. */
    var frozenRows: Int = 0
        set(value) { field = value.coerceIn(0, MAX_FROZEN_ROWS) }
    /** One past the last populated column, so exports know how wide the data is. */
    val columnCount: Int get() = rows.values.maxOfOrNull { it.lastKey() + 1 } ?: 0
    internal var onValueChange: ((CellAddress) -> Unit)? = null
    /** Called after rows or columns moved or the contents were replaced, so cached results go stale. */
    internal var onStructureChange: (() -> Unit)? = null

    /** Everything a row or column edit can change, kept so the edit can be undone. */
    class State internal constructor(
        internal val cells: List<Pair<CellAddress, SheetCell>>,
        internal val widths: Map<Int, Double>,
        internal val frozenRows: Int,
    )

    fun state(): State = State(cells().toList(), columnWidths, frozenRows)

    fun restore(state: State) = replace(state.cells, state.widths, state.frozenRows)

    /** Swaps the whole contents at once, without per-cell change events, then tells dependants once. */
    internal fun replace(cells: List<Pair<CellAddress, SheetCell>>, newWidths: Map<Int, Double> = columnWidths, frozen: Int = frozenRows) {
        rows.clear()
        widths.clear()
        cellCount = 0
        for ((address, cell) in cells) {
            if (cell.value == null && cell.format == CellFormat()) continue
            val row = rows.getOrPut(address.row) { TreeMap() }
            if (row.put(address.column, cell) == null) cellCount++
        }
        widths.putAll(newWidths)
        frozenRows = frozen
        onStructureChange?.invoke()
    }

    operator fun get(address: CellAddress): SheetCell? = rows[address.row]?.get(address.column)

    operator fun set(address: CellAddress, cell: SheetCell?) {
        val previous = get(address)
        val next = cell?.takeUnless { it.value == null && it.format == CellFormat() }
        if (previous == next) return
        if (next == null) {
            val row = rows.getValue(address.row)
            row.remove(address.column)
            if (row.isEmpty()) rows.remove(address.row)
            cellCount--
        } else {
            rows.getOrPut(address.row) { TreeMap() }[address.column] = next
            if (previous == null) cellCount++
        }
        if (previous?.value != next?.value) onValueChange?.invoke(address)
    }

    fun width(column: Int): Double = widths[column] ?: DEFAULT_WIDTH

    fun setWidth(column: Int, width: Double) {
        require(column in 0 until CellAddress.COLUMNS && width.isFinite())
        val limited = width.coerceIn(MIN_WIDTH, MAX_WIDTH)
        if (limited == DEFAULT_WIDTH) widths.remove(column) else widths[column] = limited
    }

    fun cells(
        first: CellAddress = CellAddress(0, 0),
        last: CellAddress = CellAddress(CellAddress.ROWS - 1, CellAddress.COLUMNS - 1),
    ): Sequence<Pair<CellAddress, SheetCell>> = sequence {
        for ((row, columns) in rows.subMap(first.row, true, last.row, true)) {
            for ((column, cell) in columns.subMap(first.column, true, last.column, true)) {
                yield(CellAddress(row, column) to cell)
            }
        }
    }

    companion object {
        const val DEFAULT_WIDTH = 112.0
        const val MIN_WIDTH = 36.0
        const val MAX_WIDTH = 1800.0
        const val MAX_FROZEN_ROWS = 10
    }
}

/** An ordered workbook. Formula caches belong to the workbook and are created on first use. */
class SheetBook(val sheets: List<Sheet> = listOf(Sheet("Sheet1"))) {
    init {
        require(sheets.isNotEmpty() && sheets.all { it.name.isNotBlank() })
        require(sheets.distinctBy { it.name.lowercase() }.size == sheets.size)
    }

    val formulas by lazy { SheetFormulas(sheets) }

    /** Copies of every sheet's contents, for undoing a change that touches more than one cell range. */
    fun state(): List<Sheet.State> = sheets.map { it.state() }

    fun restore(state: List<Sheet.State>) {
        require(state.size == sheets.size)
        sheets.forEachIndexed { index, sheet -> sheet.restore(state[index]) }
    }
}
