package com.xnotes.format

import com.xnotes.core.FakeImageCodec
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.History
import com.xnotes.core.history.ReplacePageItems
import com.xnotes.core.legal.PdfBatchKind
import com.xnotes.core.legal.PdfMarkBatches
import com.xnotes.core.legal.PdfMarkSource
import com.xnotes.core.legal.PdfMarkTag
import com.xnotes.core.legal.StampAnchor
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextItem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMarkBatchTest {
    private val source = PdfMarkSource(PdfBatchKind.BATES, text = "CASE-", first = 41, digits = 4,
        colour = Rgba(20, 60, 180), underline = true)
    private fun item(page: Int, id: String = "batch") =
        TextItem(Pt(10.0, 20.0), text = "CASE-0041", measurer = FakeTextMeasurer()).also {
            it.pdfMark = PdfMarkTag(id, source, page, 3, page - 1, StampAnchor.BOTTOM_RIGHT)
        }

    @Test fun batchSettingsAndLegacyBoxesSurviveDocumentReopen() {
        val doc = Document(dpi = 150)
        val a = item(1)
        val b = item(3)
        val legacy = TextItem(Pt.ZERO, text = "ordinary", measurer = FakeTextMeasurer())
        doc.pages.add(Page(600.0, 800.0).also { it.items.addAll(listOf(a, legacy)) })
        doc.pages.add(Page(600.0, 800.0).also { it.items.add(b) })
        val codec = DocumentCodec(FakeImageCodec(), FakeTextMeasurer())
        val bytes = ByteArrayOutputStream().also { codec.write(doc, it) }.toByteArray()
        val dir = Files.createTempDirectory("pdf-mark-test").toFile()
        try {
            val back = codec.read(ByteArrayInputStream(bytes), imageDir = dir)
            val first = back.pages[0].items.filterIsInstance<TextItem>()
            val last = back.pages[1].items.single()
            assertEquals(a.pdfMark, first[0].pdfMark)
            assertEquals(b.pdfMark, last.pdfMark)
            assertNull(first[1].pdfMark)
            assertEquals("CASE-0043", source.words(last.pdfMark!!))
        } finally { dir.deleteRecursively() }
    }

    @Test fun copiesAreIndependentAndLockedMembersAreExcluded() {
        val a = item(1)
        val b = item(2)
        val locked = item(3).also { it.locked = true }
        val other = item(1, "other")
        assertEquals(listOf(a, b), PdfMarkBatches.members(a, listOf(a, b, locked, other), true))
        assertTrue(PdfMarkBatches.members(locked, listOf(a, b, locked), true).isEmpty())
        PdfMarkBatches.copyIds(listOf(a, b))
        assertEquals(a.pdfMark!!.id, b.pdfMark!!.id)
        assertFalse(a.pdfMark!!.id == "batch")
        assertEquals("batch", locked.pdfMark!!.id)
    }

    @Test fun aBatchReplacementUndoesAndRedoesTogether() {
        val page = Page(600.0, 800.0)
        val a = item(1)
        val ordinary = TextItem(Pt.ZERO, text = "ordinary", measurer = FakeTextMeasurer())
        page.items.addAll(listOf(a, ordinary))
        val replacement = item(1).also { it.pdfMark = it.pdfMark!!.copy(source = source.copy(text = "NEW-")) }
        val command = ReplacePageItems(page, page.items.toList(), listOf(replacement, ordinary))
        val history = History()
        command.redo()
        history.push(command)
        assertEquals(listOf(replacement, ordinary), page.items)
        history.undo()
        assertEquals(listOf(a, ordinary), page.items)
        history.redo()
        assertEquals(listOf(replacement, ordinary), page.items)
    }

    @Test fun editingOneKeepsItInTheBatchForDeleteAndUndo() {
        val page = Page(600.0, 800.0)
        val a = item(1)
        val b = item(2)
        page.items.addAll(listOf(a, b))
        val edited = item(1).also { it.pdfMark = a.pdfMark!!.copy(source = source.copy(text = "ONE-")) }
        val history = History()
        val edit = ReplacePageItems(page, page.items.toList(), listOf(edited, b))
        edit.redo()
        history.push(edit)
        val members = PdfMarkBatches.members(b, page.items, true).toSet()
        assertEquals(setOf(edited, b), members)
        val delete = ReplacePageItems(page, page.items.toList(), page.items.filterNot { it in members })
        delete.redo()
        history.push(delete)
        assertTrue(page.items.isEmpty())
        history.undo()
        assertEquals(listOf(edited, b), page.items)
        history.undo()
        assertEquals(listOf(a, b), page.items)
        history.redo()
        history.redo()
        assertTrue(page.items.isEmpty())
    }

    @Test fun headerEditsOnlyAddNewSlotsWhereTheyAreMissing() {
        val top = StampAnchor.TOP_LEFT
        val bottom = StampAnchor.BOTTOM_RIGHT
        val initial = PdfMarkSource(PdfBatchKind.HEADER_FOOTER, slots = mapOf(top to "{file}"))
        val updated = initial.copy(slots = initial.slots + (bottom to "{page}"))
        val selected = PdfMarkTag("batch", initial, 1, 3, 0, top)
        val footer = item(2).also {
            it.pdfMark = selected.copy(source = updated, page = 2, sequence = 1, anchor = bottom)
            it.locked = true
        }
        val otherBatch = item(3, "other")

        assertEquals(emptyList<StampAnchor>(), PdfMarkBatches.newHeaderFooterAnchors(selected, updated, listOf(footer)))
        assertEquals(listOf(bottom), PdfMarkBatches.newHeaderFooterAnchors(selected, updated, listOf(otherBatch)))

        // A style-only edit should leave slots that were manually deleted missing.
        assertTrue(PdfMarkBatches.newHeaderFooterAnchors(selected.copy(source = updated), updated, emptyList()).isEmpty())
    }

    @Test fun headerTemplatesKeepTheirSlotAndSequence() {
        val header = PdfMarkSource(PdfBatchKind.HEADER_FOOTER,
            slots = mapOf(StampAnchor.TOP_LEFT to "{file} {page}/{pages} {bates}"),
            text = "B-", first = 10, digits = 3, fileName = "case.pdf", date = "2026-01-01")
        val tag = PdfMarkTag("id", header, 3, 5, 1, StampAnchor.TOP_LEFT)
        assertEquals("case.pdf 3/5 B-011", header.words(tag))
    }
}
