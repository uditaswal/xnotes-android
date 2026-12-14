package com.xnotes.core.ooxml

import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.Sheet
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetCell
import java.io.PushbackReader
import java.io.Reader
import java.io.Writer

/** Reads comma-delimited UTF-8 tables, including quoted multiline fields. */
object OfficeCsv {
    fun read(source: Reader, name: String = "Sheet1"): SheetBook {
        val sheet = Sheet(name)
        val reader = PushbackReader(source.buffered(), 1)
        val text = StringBuilder()
        var row = 0
        var column = 0
        var quoted = false
        var inQuote = false
        var closedQuote = false
        var hasRecord = false

        fun field() {
            require(row < CellAddress.ROWS && column < CellAddress.COLUMNS) { "CSV exceeds grid dimensions" }
            if (text.isNotEmpty() || quoted) {
                val value = text.toString()
                val cell = if (quoted) CellValue.Text(value) else CellValue.infer(value)
                sheet[CellAddress(row, column)] = SheetCell(cell)
                require(sheet.cellCount <= MAX_OFFICE_CELLS) { "CSV has too many cells" }
            }
            column++
            text.clear()
            quoted = false
            closedQuote = false
        }

        val first = reader.read()
        if (first != -1 && first != 0xFEFF) reader.unread(first)
        var length = 0
        while (true) {
            val next = reader.read()
            if (next < 0) break
            require(++length <= 24 * 1024 * 1024) { "CSV is too large" }
            val char = next.toChar()
            if (inQuote) {
                if (char == '"') {
                    val after = reader.read()
                    if (after == '"'.code) {
                        text.append('"')
                        length++
                    } else {
                        if (after != -1) reader.unread(after)
                        inQuote = false
                        closedQuote = true
                    }
                } else text.append(char)
                continue
            }
            when (char) {
                '"' -> {
                    require(!closedQuote && text.isEmpty()) { "Unexpected CSV quote" }
                    inQuote = true
                    quoted = true
                    hasRecord = true
                }
                ',' -> { field(); hasRecord = true }
                '\r', '\n' -> {
                    if (char == '\r') {
                        val after = reader.read()
                        if (after != -1 && after != '\n'.code) reader.unread(after)
                    }
                    field()
                    row++
                    column = 0
                    hasRecord = false
                }
                else -> {
                    require(!closedQuote) { "Unexpected character after CSV quote" }
                    text.append(char)
                    hasRecord = true
                }
            }
        }
        require(!inQuote) { "Unclosed CSV quote" }
        if (hasRecord) field()
        return SheetBook(listOf(sheet))
    }

    /** Writes the selected sheet's values. Formulas are exported as their displayed results. */
    fun write(book: SheetBook, index: Int, out: Writer) {
        val sheet = book.sheets[index]
        var row = 0
        var column = 0
        for ((address, cell) in sheet.cells()) {
            if (cell.value == null) continue
            while (row < address.row) {
                out.write("\r\n")
                row++
                column = 0
            }
            while (column < address.column) {
                out.write(','.code)
                column++
            }
            val value = book.formulas.value(index, address)
            val text = value?.display().orEmpty()
            val quote = value is CellValue.Text || text.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
            if (quote) {
                out.write('"'.code)
                out.write(text.replace("\"", "\"\""))
                out.write('"'.code)
            } else out.write(text)
        }
        if (sheet.rowCount > 0) out.write("\r\n")
        out.flush()
    }
}

internal const val MAX_OFFICE_CELLS = 250_000
