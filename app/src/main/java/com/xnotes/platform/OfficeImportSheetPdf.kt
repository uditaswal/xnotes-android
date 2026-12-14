package com.xnotes.platform

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellAlignment
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.Sheet
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetFormatting
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a workbook as a PDF: every sheet as a grid with its gridlines and its column letters and
 * row numbers, shrunk to fit the page width where it can be and split into bands of columns where
 * it cannot. The pages are what a PDF note takes ink, signatures and stamps on.
 */
internal object SheetPdf {
    private const val MARGIN = 28f
    private const val TITLE = 22f
    private const val ROW_UNITS = 22.0
    private const val HEADER_UNITS = 18.0
    private const val GUTTER_UNITS = 34.0
    private const val MAX_PAGES = 400
    private val portrait = 595 to 842
    private val landscape = 842 to 595

    /** One page of a sheet: a band of rows and a band of columns, at [scale] points per unit. */
    internal class Plan(val landscape: Boolean, val scale: Float, val columns: List<IntRange>, val rowsPerPage: Int)

    /** How a sheet of [columnWidths] (in grid units) and [rows] rows is cut into pages; no I/O, so it can be checked on a desk. */
    internal fun plan(columnWidths: List<Double>, rows: Int): Plan {
        val total = GUTTER_UNITS + columnWidths.sum()
        val natural = 0.75
        val tall = portrait.first - 2 * MARGIN
        val wide = landscape.first - 2 * MARGIN
        val isLandscape = total * natural > tall
        val usable = if (isLandscape) wide else tall
        val scale: Float = if (total * natural <= usable) natural.toFloat() else max(0.5, usable / total).toFloat()
        val bandWidth = (usable / scale) - GUTTER_UNITS
        val bands = mutableListOf<IntRange>()
        var start = 0
        var width = 0.0
        for ((column, w) in columnWidths.withIndex()) {
            if (column > start && width + w > bandWidth) {
                bands += start until column
                start = column
                width = 0.0
            }
            width += w
        }
        if (columnWidths.isNotEmpty()) bands += start until columnWidths.size
        val height = (if (isLandscape) landscape.second else portrait.second) - 2 * MARGIN - TITLE
        val rowsPerPage = max(1, ((height / scale - HEADER_UNITS) / ROW_UNITS).toInt())
        return Plan(isLandscape, scale, bands, rowsPerPage)
    }

    /** Writes [book] to [out]; the formulas are evaluated, so call it where the workbook is not being edited. */
    fun write(book: SheetBook, out: OutputStream) {
        val pdf = PdfDocument()
        try {
            var pages = 0
            for ((index, sheet) in book.sheets.withIndex()) {
                val rows = max(1, sheet.rowCount)
                val widths = List(max(1, sheet.columnCount)) { sheet.width(it) }
                val plan = plan(widths, rows)
                for (band in plan.columns) {
                    var first = 0
                    while (first < rows) {
                        if (++pages > MAX_PAGES) return finish(pdf, out)
                        val size = if (plan.landscape) landscape else portrait
                        val page = pdf.startPage(PdfDocument.PageInfo.Builder(size.first, size.second, pages).create())
                        draw(page.canvas, book, index, sheet, plan, band, first until min(rows, first + plan.rowsPerPage))
                        pdf.finishPage(page)
                        first += plan.rowsPerPage
                    }
                }
            }
            finish(pdf, out)
        } finally {
            pdf.close()
        }
    }

    private fun finish(pdf: PdfDocument, out: OutputStream) {
        pdf.writeTo(out)
        out.flush()
    }

    private fun draw(canvas: Canvas, book: SheetBook, index: Int, sheet: Sheet, plan: Plan, columns: IntRange, rows: IntRange) {
        val k = plan.scale
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A1A1A.toInt(); textSize = 9f * k / 0.75f }
        val bold = Paint(ink).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val dim = Paint(ink).apply { color = 0xFF666666.toInt(); textSize = 8f * k / 0.75f }
        val grid = Paint().apply { color = 0xFFBBBBBB.toInt(); strokeWidth = 0.5f }
        val head = Paint().apply { color = 0xFFEFEFEF.toInt() }
        val title = Paint(bold).apply { textSize = 11f }
        canvas.drawText(sheet.name, MARGIN, MARGIN, title)

        val top = MARGIN + TITLE
        val gutter = (GUTTER_UNITS * k).toFloat()
        val headerHeight = (HEADER_UNITS * k).toFloat()
        val rowHeight = (ROW_UNITS * k).toFloat()
        val lefts = FloatArray(columns.count() + 1)
        lefts[0] = MARGIN + gutter
        for ((offset, column) in columns.withIndex()) lefts[offset + 1] = lefts[offset] + (sheet.width(column) * k).toFloat()
        val right = lefts.last()
        val bottom = top + headerHeight + rowHeight * rows.count()

        canvas.drawRect(MARGIN, top, right, top + headerHeight, head)
        canvas.drawRect(MARGIN, top + headerHeight, MARGIN + gutter, bottom, head)
        for (i in 0..rows.count()) {
            val y = top + headerHeight + rowHeight * i
            canvas.drawLine(MARGIN, y, right, y, grid)
        }
        canvas.drawLine(MARGIN, top, right, top, grid)
        canvas.drawLine(MARGIN, top, MARGIN, bottom, grid)
        for (x in listOf(MARGIN + gutter) + lefts.drop(1)) canvas.drawLine(x, top, x, bottom, grid)

        for ((offset, column) in columns.withIndex()) {
            text(canvas, CellAddress.columnName(column), lefts[offset], top, lefts[offset + 1], top + headerHeight, dim, CellAlignment.CENTER)
        }
        for ((offset, row) in rows.withIndex()) {
            val y = top + headerHeight + rowHeight * offset
            text(canvas, (row + 1).toString(), MARGIN, y, MARGIN + gutter, y + rowHeight, dim, CellAlignment.CENTER)
        }
        val firstAddress = CellAddress(rows.first, columns.first)
        val lastAddress = CellAddress(rows.last, columns.last)
        for ((address, cell) in sheet.cells(firstAddress, lastAddress)) {
            val result = book.formulas.value(index, address)
            val shown = SheetFormatting.text(result, cell.format)
            if (shown.isEmpty()) continue
            val x = lefts[address.column - columns.first]
            val y = top + headerHeight + rowHeight * (address.row - rows.first)
            val alignment = if (cell.format.alignment == CellAlignment.AUTO && result is CellValue.Number) CellAlignment.RIGHT else cell.format.alignment
            text(canvas, shown, x, y, lefts[address.column - columns.first + 1], y + rowHeight, if (cell.format.bold) bold else ink, alignment)
        }
    }

    private fun text(canvas: Canvas, value: String, left: Float, top: Float, right: Float, bottom: Float, paint: Paint, align: CellAlignment) {
        val pad = 3f
        val width = paint.measureText(value)
        val x = when (align) {
            CellAlignment.CENTER -> left + (right - left - width) / 2f
            CellAlignment.RIGHT -> right - width - pad
            else -> left + pad
        }
        val baseline = top + (bottom - top) / 2f - (paint.ascent() + paint.descent()) / 2f
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        canvas.drawText(value, max(x, left + pad), baseline, paint)
        canvas.restore()
    }
}
