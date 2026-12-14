package com.xnotes.core.search

import com.xnotes.core.FakeImageCodec
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.model.Document
import com.xnotes.core.model.Stroke
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.PageBox
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.format.DocumentCodec
import com.xnotes.format.FlowXml
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoteTextExtractorTest {
    @get:Rule val temp = TemporaryFolder()
    private val measurer = FakeTextMeasurer()
    private val extractor = NoteTextExtractor(DocumentCodec(FakeImageCodec(), measurer)) { document ->
        FlowLayout(measurer).layout(document.flow, document.pages.map { PageBox(it.width, it.height) }, document.dpi)
    }

    @Test fun markdownUsesFrontmatterTitleAndIndexesTheWholeBody() {
        val bytes = """
            ---
            title: "Café hearing" # visible name
            xnotes: { paper-style: plain }
            ---
            First **paragraph**

            Second [paragraph](long-url)
        """.trimIndent().encodeToByteArray()
        val source = MarkdownSource(bytes.decodeToString())
        val document = Document.blank().apply { flow.paragraphs.addAll(source.flow().paragraphs) }
        val note = extractor.markdown("filename.md", source, document)
        assertEquals("Café hearing", note.title)
        assertEquals(source.body, note.passages.single { it.target == NoteText.Target.MARKDOWN }.text)
        assertTrue(note.passages.any { it.text == "First paragraph" && it.target == NoteText.Target.FLOW })
    }

    @Test fun bundleReadsFlowAndBoxesOnTheirPagesWithoutBuildingStrokes() {
        val flow = Document.blank().flow.apply {
            paragraphs.add(Paragraph(mutableListOf(Run("First flow"))))
            paragraphs.add(Paragraph(mutableListOf(Run("Second flow"))).apply { breakBefore = true })
        }
        val manifest = """
            {"format":"xnote","dpi":150,"pages":[
              {"width":1240,"height":1754,"items":[{"kind":"stroke","samples":[[10,20,1],[15,25,1]]}]},
              {"width":1240,"height":1754,"items":[{"text":"Indexed box","kind":"text"}]}
            ]}
        """.trimIndent().encodeToByteArray()
        val archive = temp.newFile("pages.xnote")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for ((name, bytes) in listOf(FlowXml.ENTRY_NAME to FlowXml.write(flow), "manifest.json" to manifest)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val document = archive.inputStream().use { extractor.bundle(it.channel) }
        assertTrue(document.pages.first().items.none { it is Stroke })
        val withInk = archive.inputStream().use { extractor.bundle(it.channel, includeInk = true) }
        assertEquals(2, withInk.pages.first().items.filterIsInstance<Stroke>().single().sampleCount)
        val text = extractor.typed(document)
        assertEquals(listOf("First flow", "Second flow", "Indexed box"), text.map { it.text })
        assertEquals(listOf(0, 1, 1), text.map { it.page })
    }

    @Test fun pdfKeepsPdfiumAndCachedOcrTextOnDistinctPages() {
        val fixture = listOf(File("src/androidTest/assets/fixtures/text3.pdf"), File("app/src/androidTest/assets/fixtures/text3.pdf"))
            .first { it.isFile }.readBytes().toString(Charsets.US_ASCII)
        // This fixture has literal text operands and uncompressed page streams.
        val streams = Regex("(?s)stream\\r?\\n(BT.*?)endstream").findAll(fixture).map { stream ->
            Regex("\\(([^)]*)\\) Tj").findAll(stream.groupValues[1]).joinToString(" ") { it.groupValues[1] }
        }.toList()
        val passages = extractor.pdf(streams.size, streams::get, listOf("", "OCR from page two"))
        assertEquals(listOf(0, 1, 1, 2), passages.map { it.page })
        assertTrue(passages.any { it.page == 1 && "Agreement" in it.text && it.target == NoteText.Target.PDF })
        assertTrue(passages.any { it.page == 1 && it.text == "OCR from page two" })
    }

    @Test fun sheetReturnsCellValuesAndTheirAddresses() {
        val bytes = """
            {"format":"xsheet","version":1,"sheets":[
              {"name":"Ledger","widths":[],"cells":[
                ["B4","text","Café",false,"GENERAL","AUTO"],
                ["D5","formula","2+3",false,"GENERAL","AUTO"]
              ]},
              {"name":"Inventory","widths":[],"cells":[["J8","number",42,false,"GENERAL","AUTO"]]}
            ]}
        """.trimIndent().encodeToByteArray()
        val cells = extractor.sheet(bytes).filter { it.target == NoteText.Target.CELL }
        assertEquals(listOf("Café", "5\n=2+3", "42"), cells.map { it.text })
        assertEquals(listOf(CellAddress(3, 1), CellAddress(4, 3), CellAddress(7, 9)), cells.map { it.cell })
        assertEquals(listOf(0, 0, 1), cells.map { it.page })
    }
}
