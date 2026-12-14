package com.xnotes.core.scan

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPdfWriterTest {
    private fun page(size: Int) = ScanPdfPage(ByteArray(size) { (it % 251).toByte() }, 100, 150, ScanLayout.place(100, 150, ScanPaper.A4))

    private fun write(vararg pages: ScanPdfPage): ByteArray = ByteArrayOutputStream().also { ScanPdfWriter.write(pages.toList(), it) }.toByteArray()

    @Test fun writesAPdfWhoseCrossReferenceTablePointsAtItsObjects() {
        val bytes = write(page(500), page(700))
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        val startxref = text.substringAfterLast("startxref\n").substringBefore('\n').trim().toInt()
        assertTrue(text.substring(startxref).startsWith("xref"))
        val entries = Regex("(\\d{10}) 00000 n ").findAll(text.substring(startxref)).map { it.groupValues[1].toInt() }.toList()
        // Catalog, page tree, and three objects for each of two pages.
        assertEquals(8, entries.size)
        for ((i, offset) in entries.withIndex()) {
            assertTrue("object ${i + 1} at $offset", text.substring(offset).startsWith("${i + 1} 0 obj"))
        }
    }

    @Test fun everyPageCarriesItsJpegUntouched() {
        val jpeg = page(900)
        val bytes = write(jpeg)
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.contains("/Filter /DCTDecode"))
        assertTrue(text.contains("/Count 1"))
        val start = text.indexOf("stream\n", text.indexOf("/Subtype /Image")) + "stream\n".length
        assertEquals(jpeg.jpeg.toList(), bytes.copyOfRange(start, start + 900).toList())
        assertTrue(text.contains("/Length 900"))
    }

    @Test fun theImageIsDrawnAtItsPlacementWithTheYAxisFlipped() {
        val p = page(10)
        val text = String(write(p), Charsets.ISO_8859_1)
        val bottom = p.placement.pageHeight - p.placement.top - p.placement.height
        assertTrue(text, text.contains(String.format(java.util.Locale.ROOT, "%.2f", bottom)))
        assertTrue(text.contains("/Im0 Do"))
        assertTrue(text.contains("/MediaBox [0 0 595.00 842.00]"))
    }

    @Test fun aScanWithoutPagesIsRefused() {
        assertTrue(runCatching { ScanPdfWriter.write(emptyList(), ByteArrayOutputStream()) }.isFailure)
    }
}
