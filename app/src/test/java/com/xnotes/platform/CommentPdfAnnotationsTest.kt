package com.xnotes.platform

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.CommentContent
import com.xnotes.core.model.CommentMessage
import com.xnotes.core.model.CommentThread
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentPdfAnnotationsTest {
    private val thread = CommentThread(
        Pt(500.0, 300.0), null, "indemnify", "c-9",
        CommentContent(
            listOf(
                CommentMessage("Udit", 1_789_720_071_000L, "Too broad?", "c-9"),
                CommentMessage("Ravi", 1_789_720_072_000L, "Agree, narrow it.", "r-1"),
                CommentMessage("Udit", 1_789_720_073_000L, "Done.", "r-2"),
            ),
            resolved = true,
        ),
    )

    private fun roundTrip(t: CommentThread): List<PdfCommentThread> {
        val file = File.createTempFile("comment", ".pdf").apply { deleteOnExit() }
        PDDocument().use { pdf ->
            val page = PDPage(PDRectangle.LETTER).also { pdf.addPage(it) }
            CommentPdfAnnotations.write(page, listOf(t)) { Pt(it.x, it.y) }
            pdf.save(file)
        }
        return PDDocument.load(file).use { CommentPdfAnnotations.read(it.getPage(0)) }
    }

    @Test fun threadWithRepliesSurvivesASaveAndReload() {
        val back = roundTrip(thread).single()
        assertEquals("c-9", back.id)
        assertEquals("indemnify", back.quote)
        assertEquals(listOf("Too broad?", "Agree, narrow it.", "Done."), back.content.messages.map { it.text })
        assertEquals(listOf("Udit", "Ravi", "Udit"), back.content.messages.map { it.author })
        assertTrue(back.content.resolved)
    }

    @Test fun openThreadStaysOpen() {
        val open = CommentThread(Pt(10.0, 10.0), null, "", "c-1", CommentContent(listOf(CommentMessage("A", 1L, "Hi", "c-1"))))
        assertEquals(false, roundTrip(open).single().content.resolved)
    }

    @Test fun pagesWithoutThreadsGainNoAnnotations() {
        PDDocument().use { pdf ->
            val page = PDPage(PDRectangle.LETTER).also { pdf.addPage(it) }
            CommentPdfAnnotations.write(page, emptyList()) { it }
            assertTrue(page.annotations.isEmpty())
        }
    }
}
