package com.xnotes.core.sheet

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetFormulaTest {
    private fun book(vararg cells: Pair<String, String>): SheetBook {
        val b = SheetBook()
        for ((at, input) in cells) b.sheets[0][CellAddress.parse(at)!!] = SheetCell(CellValue.input(input))
        return b
    }

    private fun value(b: SheetBook, at: String) = b.formulas.value(0, CellAddress.parse(at)!!)

    @Test
    fun arithmeticAndReferences() {
        val b = book("A1" to "2", "A2" to "3", "A3" to "=A1*A2+1")
        assertEquals(7.0, (value(b, "A3") as CellValue.Number).number, 1e-9)
    }

    @Test
    fun sumOverARange() {
        val b = book("A1" to "1", "A2" to "2", "A3" to "3", "B1" to "=SUM(A1:A3)")
        assertEquals(6.0, (value(b, "B1") as CellValue.Number).number, 1e-9)
    }

    @Test
    fun divisionByZeroIsAnError() {
        val b = book("A1" to "=1/0")
        assertEquals(CellValue.Error.DIV_ZERO, value(b, "A1"))
    }

    @Test
    fun cycleIsAnErrorNotAHang() {
        val b = book("A1" to "=B1", "B1" to "=A1")
        assertEquals(CellValue.Error.CYCLE, value(b, "A1"))
    }

    @Test
    fun editingAPrecedentUpdatesDependents() {
        val b = book("A1" to "1", "B1" to "=A1+1")
        assertEquals(2.0, (value(b, "B1") as CellValue.Number).number, 1e-9)
        b.sheets[0][CellAddress.parse("A1")!!] = SheetCell(CellValue.input("10"))
        assertEquals(11.0, (value(b, "B1") as CellValue.Number).number, 1e-9)
    }

    @Test
    fun jsonRoundTripKeepsCells() {
        val b = book("A1" to "hello", "B2" to "=1+1")
        val back = SheetJson.read(SheetJson.write(b))
        assertEquals("hello", (back.sheets[0][CellAddress.parse("A1")!!]!!.value as CellValue.Text).text)
        assertEquals(2.0, (back.formulas.value(0, CellAddress.parse("B2")!!) as CellValue.Number).number, 1e-9)
    }
}
