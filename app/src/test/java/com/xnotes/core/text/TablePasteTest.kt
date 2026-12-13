package com.xnotes.core.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TablePasteTest {
    @Test
    fun importsTsvAndQuotedCsv() {
        val tsv = TablePaste.parse("a\tb\r\nc\t", TableStyle())!!
        assertEquals(listOf("a", "b", "c", ""), tsv.map { it.plainText() })
        assertEquals(2, CellIndex(tsv).tables.single().rows)
        val csv = TablePaste.parse("a,b\n\"one,two\",\"first\nsecond\"", TableStyle())!!
        assertEquals(listOf("a", "b", "one,two", "first", "second"), csv.map { it.plainText() })
        assertFalse(csv.last().cellStart)
        assertEquals(2, CellIndex(csv).tables.single().rows)
        assertNull(TablePaste.parse("Hello, world.", TableStyle()))
    }

    @Test
    fun importsMarkdownColumnAlignment() {
        val paras = TablePaste.parse("| A | B |\n| :--- | ---: |\n| C | D |", TableStyle())!!
        val block = CellIndex(paras).tables.single()
        assertTrue(block.table.style.headerRow)
        assertEquals(ParaAlign.RIGHT, paras[block.cellFirstPara(1, 1)].align)
    }

    @Test
    fun lastRowEnterAndColumnAlignmentAreUndoable() {
        val flow = TextFlow()
        val editor = TableEditor(flow)
        editor.insertTable(FlowPos.START, 2, 2, TableStyle())
        val table = CellIndex(flow.paragraphs).tables.single().table
        assertNull(editor.enterLastRow(editor.cellPos(table, 0, 0)))
        val (add, caret) = editor.enterLastRow(editor.cellPos(table, 1, 0))!!
        assertEquals(editor.cellPos(table, 2, 0), caret)
        val align = editor.alignColumn(table, 1, ParaAlign.CENTER)!!
        val rightColumn = CellIndex(flow.paragraphs).tables.single().let { block ->
            (0 until block.rows).map { flow.paragraphs[block.cellFirstPara(it, 1)] }
        }
        assertTrue(rightColumn.all { it.align == ParaAlign.CENTER })
        align.undo()
        assertTrue(rightColumn.all { it.align == ParaAlign.LEFT })
        add.undo()
        assertEquals(2, CellIndex(flow.paragraphs).tables.single().rows)
    }
}
