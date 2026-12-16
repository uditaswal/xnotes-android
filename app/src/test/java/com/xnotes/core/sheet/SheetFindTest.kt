package com.xnotes.core.sheet

import com.xnotes.core.history.History
import com.xnotes.core.search.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetFindTest {
    private val a1 = CellAddress(0, 0)
    private val b1 = CellAddress(0, 1)
    private val a2 = CellAddress(1, 0)
    private val format = CellFormat(bold = true, number = CellNumberFormat.DECIMAL)

    private fun book() = SheetBook(listOf(Sheet("First"), Sheet("Second"))).also {
        it.sheets[0][a1] = SheetCell(CellValue.Text("Cat cat scatter"), format)
        it.sheets[0][b1] = SheetCell(CellValue.Formula("A1&\"cat\""))
        it.sheets[0][a2] = SheetCell(CellValue.Text("cat"))
        it.sheets[1][a1] = SheetCell(CellValue.Text("cat cat"))
    }

    @Test fun findsEachOccurrenceInOrderAndHonoursScopeAndOptions() {
        val book = book()
        val matches = SheetFind.matches(book, SearchQuery("cat", wholeWords = true), null)
        assertEquals(6, matches.size)
        assertEquals(listOf(0, 4), matches.take(2).map { it.start })
        assertFalse(matches[2].replaceable)
        assertEquals(1, matches.last().sheet)
        assertEquals(1, SheetFind.matches(book, SearchQuery("Cat", matchCase = true), 0).size)
        assertEquals(4, SheetFind.matches(book, SearchQuery("cat", wholeWords = true), 0).size)
        assertTrue(SheetFind.matches(book, SearchQuery(""), null).isEmpty())
    }

    @Test fun replaceAllIsOneUndoAcrossSheetsAndPreservesFormatsAndFormulas() {
        val book = book()
        val plan = SheetFind.replacement(book, SearchQuery("cat", wholeWords = true), null, "")
        assertEquals(5, plan.replaced)
        assertEquals(1, plan.skipped)
        val command = SheetReplaceCommand(book, plan)
        val history = History()
        command.redo()
        history.push(command)
        assertEquals(SheetCell(CellValue.Text("  scatter"), format), book.sheets[0][a1])
        assertEquals(CellValue.Formula("A1&\"cat\""), book.sheets[0][b1]?.value)
        assertEquals(CellValue.Text(" "), book.sheets[1][a1]?.value)
        history.undo()
        assertFalse(history.canUndo)
        assertEquals(CellValue.Text("Cat cat scatter"), book.sheets[0][a1]?.value)
        assertEquals(CellValue.Text("cat cat"), book.sheets[1][a1]?.value)
        history.redo()
        assertEquals(SheetCell(CellValue.Text("  scatter"), format), book.sheets[0][a1])
    }

    @Test fun replacingOneKeepsTextLiteralAndNeverUsesFormulaResults() {
        val book = book()
        val query = SearchQuery("cat", wholeWords = true)
        val first = SheetFind.matches(book, query, 0).first()
        val plan = SheetFind.replacement(book, query, 0, "=SUM(A1)", first)
        SheetReplaceCommand(book, plan).redo()
        assertEquals(CellValue.Text("=SUM(A1) cat scatter"), book.sheets[0][a1]?.value)
        assertEquals(1, plan.replaced)
        val formula = SheetFind.matches(book, query, 0).first { !it.replaceable }
        val skipped = SheetFind.replacement(book, query, 0, "dog", formula)
        assertEquals(1, skipped.skipped)
        assertTrue(skipped.cells.isEmpty())
    }

    @Test fun normalizedMatchesUseOriginalOffsetsWithoutOverlappingCharacters() {
        val book = SheetBook().also { it.sheets[0][a1] = SheetCell(CellValue.Text("café ﬀ")) }
        val accent = SheetFind.replacement(book, SearchQuery("cafe"), 0, "tea")
        SheetReplaceCommand(book, accent).redo()
        assertEquals(CellValue.Text("tea ﬀ"), book.sheets[0][a1]?.value)
        val partial = SheetFind.replacement(book, SearchQuery("f"), 0, "x")
        assertEquals(0, partial.replaced)
        assertEquals(1, partial.skipped)
        assertFalse(SheetFind.matches(book, SearchQuery("f"), 0).single().replaceable)
        val ligature = SheetFind.replacement(book, SearchQuery("ff"), 0, "x")
        assertEquals(1, ligature.replaced)
        SheetReplaceCommand(book, ligature).redo()
        assertEquals(CellValue.Text("tea x"), book.sheets[0][a1]?.value)
    }

    @Test fun clearingACellKeepsItsFormatAndReopensAsBlank() {
        val book = SheetBook().also { it.sheets[0][a1] = SheetCell(CellValue.Text("clear"), format) }
        val plan = SheetFind.replacement(book, SearchQuery("clear"), 0, "")
        SheetReplaceCommand(book, plan).redo()
        val reopened = SheetJson.read(SheetJson.write(book)).sheets[0][a1]!!
        assertEquals(null, reopened.value)
        assertEquals("", reopened.inputText())
        assertEquals(format, reopened.format)
    }
}
