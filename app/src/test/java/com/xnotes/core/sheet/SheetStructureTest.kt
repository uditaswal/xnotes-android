package com.xnotes.core.sheet

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetStructureTest {
    private fun at(text: String) = CellAddress.parse(text)!!

    private fun book(vararg cells: Pair<String, String>): SheetBook {
        val b = SheetBook()
        for ((address, input) in cells) b.sheets[0][at(address)] = SheetCell(CellValue.input(input))
        return b
    }

    private fun SheetBook.input(address: String) = sheets[0][at(address)]?.inputText()
    private fun SheetBook.number(address: String) = (formulas.value(0, at(address)) as CellValue.Number).number

    @Test fun insertingARowMovesCellsAndKeepsFormulasPointingAtTheSameData() {
        val b = book("A1" to "10", "A2" to "20", "A3" to "=A1+A2", "B1" to "=SUM(A1:A2)")
        b.insert(0, SheetAxis.ROW, 1)
        assertEquals("10", b.input("A1"))
        assertNull(b.input("A2"))
        assertEquals("20", b.input("A3"))
        assertEquals("=A1+A3", b.input("A4"))
        assertEquals("=SUM(A1:A3)", b.input("B1")) // the range grew around the new row
        assertEquals(30.0, b.number("A4"), 1e-9)
    }

    @Test fun deletingARowDropsItsCellsAndMarksFormulasThatReadThem() {
        val b = book("A1" to "10", "A2" to "20", "A3" to "30", "B3" to "=A2", "B4" to "=A3", "B5" to "=SUM(A1:A3)")
        b.delete(0, SheetAxis.ROW, 1)
        assertEquals("10", b.input("A1"))
        assertEquals("30", b.input("A2"))
        assertEquals("=#REF!", b.input("B2")) // was B3, read the deleted A2
        assertEquals("=A2", b.input("B3")) // was B4, read A3 which moved up
        assertEquals("=SUM(A1:A2)", b.input("B4")) // the range shrank
        assertEquals(CellValue.Error.REF, b.formulas.value(0, at("B2")))
        assertEquals(40.0, b.number("B4"), 1e-9)
    }

    @Test fun columnsShiftTheSameWayAndTakeTheirWidthsAlong() {
        val b = book("A1" to "1", "B1" to "2", "C1" to "=A1+B1")
        b.sheets[0].setWidth(1, 200.0)
        b.insert(0, SheetAxis.COLUMN, 1)
        assertEquals("1", b.input("A1"))
        assertEquals("2", b.input("C1"))
        assertEquals("=A1+C1", b.input("D1"))
        assertEquals(200.0, b.sheets[0].width(2), 1e-9)
        assertEquals(Sheet.DEFAULT_WIDTH, b.sheets[0].width(1), 1e-9)
        b.delete(0, SheetAxis.COLUMN, 0)
        assertEquals("2", b.input("B1"))
        assertEquals("=#REF!+B1", b.input("C1"))
    }

    @Test fun referencesFromAnotherSheetFollowTheMove() {
        val b = SheetBook(listOf(Sheet("Data"), Sheet("Report")))
        b.sheets[0][at("A1")] = SheetCell(CellValue.Number(5.0))
        b.sheets[1][at("A1")] = SheetCell(CellValue.Formula("Data!A1*2"))
        b.sheets[1][at("A2")] = SheetCell(CellValue.Formula("A1"))
        b.insert(0, SheetAxis.ROW, 0)
        assertEquals("Data!A2*2", (b.sheets[1][at("A1")]!!.value as CellValue.Formula).expression)
        assertEquals("A1", (b.sheets[1][at("A2")]!!.value as CellValue.Formula).expression) // its own sheet did not move
        assertEquals(CellValue.Number(10.0), b.formulas.value(1, at("A1")))
    }

    @Test fun absoluteMarkersSurviveAShift() {
        assertEquals("\$A\$3+B\$4", SheetFormulaParser.shift("\$A\$2+B\$3", "S", "S", rows = true, at = 0, delta = 1))
    }

    @Test fun structureEditsUndoByRestoringTheSnapshot() {
        val b = book("A1" to "1", "A2" to "=A1")
        val before = b.state()
        b.insert(0, SheetAxis.ROW, 0)
        assertEquals("=A2", b.input("A3"))
        b.restore(before)
        assertEquals("1", b.input("A1"))
        assertEquals("=A1", b.input("A2"))
        assertEquals(1.0, b.number("A2"), 1e-9)
    }

    @Test fun sortKeepsTheFrozenHeaderAndSendsBlanksLast() {
        val b = book("A1" to "Name", "A2" to "pear", "A3" to "Apple", "A5" to "fig", "B2" to "1", "B3" to "2", "B5" to "3")
        b.sheets[0].frozenRows = 1
        assertTrue(b.sortRows(0, 0, ascending = true))
        assertEquals("Name", b.input("A1"))
        assertEquals("Apple", b.input("A2"))
        assertEquals("fig", b.input("A3"))
        assertEquals("pear", b.input("A4"))
        assertNull(b.input("A5")) // the blank row is last
        assertEquals("2", b.input("B2")) // a row travels whole
        assertTrue(b.sortRows(0, 0, ascending = false))
        assertEquals("pear", b.input("A2"))
        assertNull(b.input("A5"))
    }

    @Test fun sortPutsNumbersBeforeTextAndMovesFormulasAsACopy() {
        val b = book("A1" to "10", "A2" to "text", "A3" to "2", "B1" to "=A1*2", "B3" to "=A3*2")
        assertTrue(b.sortRows(0, 0, ascending = true))
        assertEquals("2", b.input("A1"))
        assertEquals("10", b.input("A2"))
        assertEquals("text", b.input("A3"))
        assertEquals("=A1*2", b.input("B1"))
        assertEquals("=A2*2", b.input("B2"))
        assertEquals(4.0, b.number("B1"), 1e-9)
        assertFalse(b.sortRows(0, 0, ascending = true)) // already in order
    }

    @Test fun todayIsTodaysSerialNumber() {
        val b = book("A1" to "=TODAY()")
        val serial = SheetFormatting.serial(LocalDate.now())
        assertEquals(serial, b.number("A1"), 1.0) // a test straddling midnight may be a day out
        assertEquals(LocalDate.of(1900, 1, 1), SheetFormatting.date(2.0))
        assertEquals("2023-03-15", SheetFormatting.text(CellValue.Number(SheetFormatting.serial(LocalDate.of(2023, 3, 15))), CellFormat(number = CellNumberFormat.DATE)))
    }

    @Test fun theRequiredFunctionsAllEvaluate() {
        val b = book(
            "A1" to "1", "A2" to "2", "A3" to "6",
            "B1" to "=SUM(A1:A3)", "B2" to "=AVERAGE(A1:A3)", "B3" to "=MIN(A1:A3)", "B4" to "=MAX(A1:A3)",
            "B5" to "=COUNT(A1:A3)", "B6" to "=IF(A3>5,10,20)", "B7" to "=ROUND(2.567,1)",
        )
        assertEquals(9.0, b.number("B1"), 1e-9)
        assertEquals(3.0, b.number("B2"), 1e-9)
        assertEquals(1.0, b.number("B3"), 1e-9)
        assertEquals(6.0, b.number("B4"), 1e-9)
        assertEquals(3.0, b.number("B5"), 1e-9)
        assertEquals(10.0, b.number("B6"), 1e-9)
        assertEquals(2.6, b.number("B7"), 1e-9)
    }

    @Test fun frozenRowsAndDatesSurviveTheJsonFile() {
        val b = book("A1" to "x")
        b.sheets[0].frozenRows = 1
        b.sheets[0][at("B1")] = SheetCell(CellValue.Number(45000.0), CellFormat(number = CellNumberFormat.DATE))
        val back = SheetJson.read(SheetJson.write(b))
        assertEquals(1, back.sheets[0].frozenRows)
        assertEquals(CellNumberFormat.DATE, back.sheets[0][at("B1")]!!.format.number)
        assertEquals(0, SheetJson.read(SheetJson.write(book("A1" to "y"))).sheets[0].frozenRows)
    }

    @Test fun fillCopiesFormulasWithRelativeReferences() {
        val source = SheetCell(CellValue.Formula("A1*B1+1"))
        val filled = source.filledFrom(at("C1"), at("C3"))
        assertEquals(CellValue.Formula("A3*B3+1"), filled.value)
    }
}
