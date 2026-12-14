package com.xnotes.core.ooxml

import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellNumberFormat
import com.xnotes.core.sheet.CellValue
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeXlsxTest {
    private fun at(text: String) = CellAddress.parse(text)!!

    @Test fun sampleWorkbookKeepsValuesAndFormulas() {
        val book = OfficeXlsx.read(ByteArrayInputStream(OfficeFixtures.sampleXlsx()))
        assertEquals(listOf("Fees"), book.sheets.map { it.name })
        val sheet = book.sheets[0]
        assertEquals(CellValue.Number(6.0), sheet[at("A1")]!!.value)
        assertEquals(CellValue.Formula("A1*B1+1"), sheet[at("C1")]!!.value)
        assertEquals(CellValue.Number(31.0), book.formulas.value(0, at("C1")))
    }

    @Test fun sheetsWidthsFormatsAndTheFrozenRowSurvive() {
        val book = OfficeXlsx.read(ByteArrayInputStream(OfficeFixtures.workbook()))
        assertEquals(listOf("Fees", "Notes"), book.sheets.map { it.name })
        val fees = book.sheets[0]
        assertEquals(1, fees.frozenRows)
        assertTrue(fees.width(0) > 100.0)
        assertEquals(CellNumberFormat.PERCENT, fees[at("B2")]!!.format.number)
        assertEquals(CellNumberFormat.DATE, fees[at("C2")]!!.format.number)
        assertEquals(0, book.sheets[1].frozenRows)
        // A formula on the second sheet reads the first.
        assertEquals(CellValue.Number(0.25), book.formulas.value(1, at("A1")))
    }

    @Test fun exportThenImportIsLossless() {
        val book = OfficeXlsx.read(ByteArrayInputStream(OfficeFixtures.workbook()))
        val out = ByteArrayOutputStream()
        OfficeXlsx.write(book, out)
        val again = OfficeXlsx.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(book.sheets.map { it.name }, again.sheets.map { it.name })
        assertEquals(1, again.sheets[0].frozenRows)
        assertEquals(book.sheets[0].width(0), again.sheets[0].width(0), 0.5)
        assertEquals(CellValue.Text("Filing"), again.sheets[0][at("A2")]!!.value)
        assertEquals(CellNumberFormat.PERCENT, again.sheets[0][at("B2")]!!.format.number)
        assertEquals(CellNumberFormat.DATE, again.sheets[0][at("C2")]!!.format.number)
        assertEquals(CellValue.Formula("SUM(Fees!B2:B2)"), again.sheets[1][at("A1")]!!.value)
    }
}
