package com.xnotes.core.text

import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.model.ImageData
import com.xnotes.format.FlowXml
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowMediaTest {
    @Test
    fun imageMovesWithTheFlowAndRoundTripsWithItsCaption() {
        val file = File("picture.png")
        val image = FlowImage("sample", ImageData(file, 800, 400), 0, 180.0, "A caption")
        val flow = TextFlow().apply {
            margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
            snapToRuling = false
        }
        val ed = FlowEditor(flow)
        val (_, at) = ed.insertText(FlowPos.START, FlowImage.CHARACTER.toString(), CharStyle(image = image))
        ed.insertText(at, "after")
        assertNull(flow.paragraphs.single().runs.last().style.image)
        val restored = TextFlow()
        FlowXml.readInto(restored, FlowXml.write(flow), mapOf(image.assetName to file))
        val restoredImage = restored.paragraphs.single().runs.first().style.image!!
        assertEquals("A caption", restoredImage.caption)
        assertEquals(file, restoredImage.source.file)
        assertEquals(false, restored.snapToRuling)

        val layout = FlowLayout(FakeTextMeasurer())
        val frame = layout.layout(restored, listOf(PageBox(120.0, 300.0)), 150)
        val rect = frame.lines.first().second.segs.single().imageRect!!
        assertEquals(120.0, rect.w, 1e-8)
        assertEquals(60.0, rect.h, 1e-8)
        assertEquals("after", frame.lines.last().second.segs.single().text)
    }

    @Test
    fun rendersLocalVideoCardsAndWikilinksWithTheirTapTargets() {
        val address = "https://youtu.be/dQw4w9WgXcQ"
        val flow = TextFlow()
        FlowEditor(flow).insertText(FlowPos.START, "$address\n[[Case notes]]")
        val frame = FlowLayout(FakeTextMeasurer()).layout(flow, listOf(PageBox(600.0, 600.0)), 150)
        val card = frame.pages.single().lines.first()
        assertEquals("youtu.be / dQw4w9WgXcQ", card.segs.single().cardTitle)
        assertEquals(address, frame.linkAt(0, com.xnotes.core.geometry.Pt(card.xs[0] + 4, card.baseline), 0.0))
        val wiki = frame.pages.single().lines.last()
        val link = frame.linkAt(0, com.xnotes.core.geometry.Pt(wiki.xs[0] + 4, wiki.baseline), 0.0)
        assertEquals("Case notes", WikiLinks.target(link!!))
        assertNull(VideoLink.parse("https://youtube.com.example.org/watch?v=dQw4w9WgXcQ"))
        assertEquals("vimeo.com / 123", VideoLink.parse("https://vimeo.com/123")?.title)
    }

    @Test
    fun slashDividerLeavesFollowingTextAndCanBeUndone() {
        val flow = TextFlow()
        FlowEditor(flow).insertText(FlowPos.START, "/dividerExisting text")
        val query = SlashCommands.queryAt(flow, FlowPos(0, 8))!!
        val entry = SlashCommands.candidates(query).single()
        assertEquals(SlashCommands.Kind.DIVIDER, entry.kind)
        val (_, caret) = SlashCommands.strip(flow, query)
        val result = InputRules.insertDivider(flow, caret)
        assertTrue(flow.paragraphs.first().rule)
        assertEquals("Existing text", flow.paragraphs.last().plainText())
        result.command!!.undo()
        assertEquals("Existing text", flow.plainText())
    }

    @Test
    fun suggestsNotesAtAnOpenWikilink() {
        val flow = TextFlow()
        val (_, at) = FlowEditor(flow).insertText(FlowPos.START, "See [[case")
        val query = WikiLinks.queryAt(flow, at)!!
        assertEquals("case", query.text)
        val notes = listOf(WikiNote("Other case", "other"), WikiNote("Case notes", "target"), WikiNote("Agenda", "agenda"))
        assertEquals(listOf("target", "other"), WikiLinks.suggestions(WikiLinkLookup { notes }, query.text).map { it.destination })
        FlowEditor(flow).insertText(at, "]]")
        assertTrue(WikiLinks.find(flow.plainText()).isNotEmpty())
        assertNull(WikiLinks.queryAt(flow, flow.endPos()))
    }
}
