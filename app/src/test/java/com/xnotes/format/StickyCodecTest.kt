package com.xnotes.format

import com.xnotes.core.FakeImageCodec
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.StickyColor
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.io.StringWriter
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickyCodecTest {
    private fun sample() = StickyItem(
        Pt(120.5, 340.25), "Udit", 1_789_720_071_123L, "note-1",
        StickyContent("Call the client\nbefore Friday", StickyColor.LILAC, "Follow up"),
    )

    @Test fun itemRoundTripsThroughItsOwnCodec() {
        val w = StringWriter()
        StickyCodec.write(JsonWrite(w), sample())
        val p = JsonPull(StringReader(w.toString()))
        p.beginObject()
        assertEquals("kind", p.nextName())
        assertEquals(StickyItem.KIND, p.nextString())
        assertEquals("sticky", p.nextName())
        val back = StickyCodec.read(p)!!
        assertEquals("note-1", back.id)
        assertEquals(Pt(120.5, 340.25), back.anchor)
        assertEquals("Udit", back.author)
        assertEquals(1_789_720_071_123L, back.created)
        assertEquals(StickyColor.LILAC, back.content.color)
        assertEquals("Call the client\nbefore Friday", back.content.text)
        assertEquals("Follow up", back.content.title)
        assertEquals("Follow up", back.preview)
    }

    @Test fun legacyNotesKeepTheirBodyAndUseItForThePreview() {
        val p = JsonPull(StringReader("""{"id":"old","x":12,"y":34,"text":"\n First line\nSecond line","color":"blue"}"""))
        val note = StickyCodec.read(p)!!
        assertEquals("", note.content.title)
        assertEquals("\n First line\nSecond line", note.content.text)
        assertEquals("First line", note.preview)
    }

    @Test fun unknownColourFallsBackToYellowAndBadAnchorIsDropped() {
        assertEquals(StickyColor.YELLOW, StickyColor.fromId("magenta"))
        assertEquals(StickyColor.YELLOW, StickyColor.fromId(null))
        val p = JsonPull(StringReader("""{"id":"a","text":"x","color":"magenta"}"""))
        assertNull(StickyCodec.read(p))
    }

    @Test fun sixDistinctColours() {
        assertEquals(6, StickyColor.entries.size)
        assertEquals(6, StickyColor.entries.map { it.paper }.toSet().size)
        assertEquals(6, StickyColor.entries.map { it.id }.toSet().size)
    }

    @Test fun pageNoteKeepsItsStickies() {
        val codec = DocumentCodec(FakeImageCodec(), FakeTextMeasurer())
        val doc = Document(dpi = 150).also { it.pages.add(Page(400.0, 600.0).also { page -> page.items.add(sample()) }) }
        val out = ByteArrayOutputStream().also { codec.write(doc, it) }
        val back = codec.read(ByteArrayInputStream(out.toByteArray()), imageDir = Files.createTempDirectory("sticky-doc").toFile())
        val note = back.pages[0].items.filterIsInstance<StickyItem>().single()
        assertEquals("note-1", note.id)
        assertEquals(StickyColor.LILAC, note.content.color)
        assertEquals("Follow up", note.content.title)
        assertEquals(Pt(120.5, 340.25), note.anchor)
    }

    @Test fun canvasKeepsItsStickies() {
        val codec = CanvasCodec(FakeImageCodec(), FakeTextMeasurer())
        val doc = InfiniteDocument(dpi = 150).also { it.add(sample()) }
        val out = ByteArrayOutputStream().also { codec.write(doc, it) }
        val back = codec.read(ByteArrayInputStream(out.toByteArray()), imageDir = Files.createTempDirectory("sticky-canvas").toFile())
        val note = back.items.filterIsInstance<StickyItem>().single()
        assertNotNull(note)
        assertEquals("Udit", note.author)
        assertEquals("Call the client\nbefore Friday", note.content.text)
        assertEquals("Follow up", note.content.title)
        assertTrue(note.created > 0)
    }

    @Test fun geometryUndoRestoresTheAnchor() {
        val item = sample()
        val snap = item.snapshotGeometry()
        item.translate(10.0, -5.0)
        assertEquals(Pt(130.5, 335.25), item.anchor)
        item.restoreGeometry(snap)
        assertEquals(Pt(120.5, 340.25), item.anchor)
    }
}
