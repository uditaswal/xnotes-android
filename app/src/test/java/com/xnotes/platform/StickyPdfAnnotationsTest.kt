package com.xnotes.platform

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.StickyColor
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickyPdfAnnotationsTest {
    private val note = StickyItem(
        Pt(100.0, 200.0), "Udit", 1_789_720_071_000L, "id-7",
        StickyContent("Check clause 4", StickyColor.MINT, "Review"),
    )

    @Test fun writesATextAnnotationWithTheStickyColour() {
        val file = File.createTempFile("sticky", ".pdf").apply { deleteOnExit() }
        PDDocument().use { pdf ->
            val page = PDPage(PDRectangle.LETTER).also { pdf.addPage(it) }
            StickyPdfAnnotations.write(page, listOf(note)) { Pt(it.x, it.y) }
            pdf.save(file)
        }
        PDDocument.load(file).use { pdf ->
            val text = pdf.getPage(0).annotations.filterIsInstance<PDAnnotationText>().single()
            assertEquals("Check clause 4", text.contents)
            assertEquals("Udit", text.titlePopup)
            assertEquals("Review", text.cosObject.getString(com.tom_roush.pdfbox.cos.COSName.getPDFName("Subj")))
            assertEquals("id-7", text.annotationName)
            val rgb = text.color.components
            assertEquals(StickyColor.MINT.paper.r / 255f, rgb[0], 1e-3f)
            assertEquals(StickyColor.MINT.paper.g / 255f, rgb[1], 1e-3f)
            assertEquals(StickyColor.MINT.paper.b / 255f, rgb[2], 1e-3f)
            assertEquals(100f, text.rectangle.lowerLeftX, 1e-3f)
        }
    }

    @Test fun anAnchorOutsideThePageIsKeptOnIt() {
        PDDocument().use { pdf ->
            val page = PDPage(PDRectangle.LETTER).also { pdf.addPage(it) }
            StickyPdfAnnotations.write(page, listOf(StickyItem(Pt(9000.0, -50.0)))) { Pt(it.x, it.y) }
            val rect = page.annotations.single().rectangle
            assertTrue(rect.upperRightX <= page.cropBox.upperRightX + 1e-3f)
            assertTrue(rect.lowerLeftY >= page.cropBox.lowerLeftY - 1e-3f)
        }
    }

    @Test fun pagesWithoutStickiesGainNoAnnotations() {
        PDDocument().use { pdf ->
            val page = PDPage(PDRectangle.LETTER).also { pdf.addPage(it) }
            StickyPdfAnnotations.write(page, emptyList()) { it }
            assertTrue(page.annotations.isEmpty())
        }
    }
}
