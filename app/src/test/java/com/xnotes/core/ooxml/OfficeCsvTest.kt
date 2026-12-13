package com.xnotes.core.ooxml

import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellValue
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringReader
import java.io.StringWriter

class OfficeCsvTest {
    @Test
    fun quotedFieldsWithCommasAndNewlinesSurvive() {
        val book = OfficeCsv.read(StringReader("a,\"b,c\",\"line1\nline2\"\n1,2,3\n"))
        val sheet = book.sheets[0]
        assertEquals("b,c", (sheet[CellAddress(0, 1)]!!.value as CellValue.Text).text)
        assertEquals("line1\nline2", (sheet[CellAddress(0, 2)]!!.value as CellValue.Text).text)
        assertEquals(3.0, (sheet[CellAddress(1, 2)]!!.value as CellValue.Number).number, 1e-9)
    }

    @Test
    fun writeThenReadIsStable() {
        val book = OfficeCsv.read(StringReader("x,\"y,z\"\n4,5\n"))
        val out = StringWriter()
        OfficeCsv.write(book, 0, out)
        val again = OfficeCsv.read(StringReader(out.toString()))
        assertEquals((book.sheets[0][CellAddress(0, 1)]!!.value as CellValue.Text).text, (again.sheets[0][CellAddress(0, 1)]!!.value as CellValue.Text).text)
    }
}
