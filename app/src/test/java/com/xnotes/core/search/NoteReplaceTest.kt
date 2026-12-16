package com.xnotes.core.search

import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.TextItem
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteReplaceTest {
    @Test
    fun replacesFlowAndBoxesTogetherAndRestoresBothOnUndo() {
        val styled = CharStyle(bold = true)
        val paragraph = Paragraph(mutableListOf(Run("Café", styled), Run(" and coffees")))
        val box = TextItem(Pt(0.0, 0.0), text = "cafe Cafe", measurer = FakeTextMeasurer())
        val document = Document(mutableListOf(Page(100.0, 100.0, mutableListOf(box))))
        document.flow.paragraphs.add(paragraph)

        val result = NoteReplace.apply(document, SearchQuery("cafe", wholeWords = true), "tea", null)

        assertEquals(3, result.replaced)
        assertEquals("tea and coffees", paragraph.plainText())
        assertEquals(styled, paragraph.runs.first().style)
        assertEquals("tea tea", box.text)
        val command = requireNotNull(result.command)
        command.undo()
        assertEquals("Café and coffees", paragraph.plainText())
        assertEquals("cafe Cafe", box.text)
        command.redo()
        assertEquals("tea tea", box.text)
    }

    @Test
    fun partialCompatibilityMatchesDoNotDeleteOtherCharacters() {
        val document = Document()
        document.flow.paragraphs.add(Paragraph(mutableListOf(Run("ﬁnd f"))))

        val result = NoteReplace.apply(document, SearchQuery("f"), "z", null)

        assertEquals(1, result.replaced)
        assertEquals(1, result.skipped)
        assertEquals("ﬁnd z", document.flow.plainText())
        requireNotNull(result.command).undo()
        val whole = NoteReplace.apply(document, SearchQuery("fi"), "wi", null)
        assertEquals(1, whole.replaced)
        assertEquals("wind f", document.flow.plainText())
    }

    @Test
    fun replacingTheCurrentHitAllowsDeletionAndSkipsLockedContent() {
        val box = TextItem(Pt(0.0, 0.0), text = "one one", measurer = FakeTextMeasurer())
        val document = Document(mutableListOf(Page(100.0, 100.0, mutableListOf(box))))
        val query = SearchQuery("one")
        val hit = SearchHit(0, SearchTarget.Box(box), SearchText.of(box.text), 4, 7)

        val edit = NoteReplace.apply(document, query, "", hit)
        assertEquals("one ", box.text)
        assertEquals(1, edit.replaced)
        requireNotNull(edit.command).undo()
        box.locked = true
        val skipped = NoteReplace.apply(document, query, "", null)
        assertNull(skipped.command)
        assertEquals(2, skipped.skipped)
        assertTrue(box.locked)
    }
}
