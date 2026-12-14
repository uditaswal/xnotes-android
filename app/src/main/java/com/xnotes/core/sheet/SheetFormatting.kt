package com.xnotes.core.sheet

import java.text.NumberFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** How a computed cell value reads on screen and on a printed page. */
object SheetFormatting {
    /** Day zero of a spreadsheet date: serial 1 is 1900-01-01 once Excel's invented leap day is skipped. */
    private val epoch = LocalDate.of(1899, 12, 30)

    /** The serial day number a spreadsheet stores for [date]. */
    fun serial(date: LocalDate): Double = ChronoUnit.DAYS.between(epoch, date).toDouble()

    fun date(serial: Double): LocalDate = epoch.plusDays(Math.floor(serial).toLong())

    /** The text of [result] under [format]; blanks are empty, numbers follow the cell's number format. */
    fun text(result: CellValue?, format: CellFormat, locale: Locale = Locale.getDefault()): String {
        val number = result as? CellValue.Number ?: return result?.display().orEmpty()
        return when (format.number) {
            CellNumberFormat.GENERAL -> number.display()
            CellNumberFormat.DECIMAL -> NumberFormat.getNumberInstance(locale).apply {
                minimumFractionDigits = 2
                maximumFractionDigits = 2
            }.format(number.number)
            CellNumberFormat.PERCENT -> NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 2 }.format(number.number)
            CellNumberFormat.DATE -> runCatching { date(number.number).toString() }.getOrDefault(number.display())
        }
    }
}
