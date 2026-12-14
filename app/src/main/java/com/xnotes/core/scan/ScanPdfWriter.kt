package com.xnotes.core.scan

import java.io.OutputStream
import java.util.Locale

/** One page of a scan PDF: a JPEG, its size in pixels, and where it sits on the page. */
class ScanPdfPage(val jpeg: ByteArray, val pixelWidth: Int, val pixelHeight: Int, val placement: ScanPlacement)

/**
 * Writes a PDF whose every page is one JPEG, stored as it is (DCTDecode) so the file is as small as
 * the JPEG settings make it. Android's own PdfDocument would store the pixels uncompressed, which
 * is why this writer exists. Plain PDF 1.4: a catalog, a page tree, then page, content and image
 * objects for each page, and a cross-reference table.
 */
object ScanPdfWriter {
    fun write(pages: List<ScanPdfPage>, out: OutputStream) {
        require(pages.isNotEmpty()) { "A scan needs at least one page" }
        val writer = Counting(out)
        val offsets = ArrayList<Long>()
        writer.ascii("%PDF-1.4\n")
        writer.bytes(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        fun obj(body: () -> Unit) {
            offsets.add(writer.count)
            writer.ascii("${offsets.size} 0 obj\n")
            body()
            writer.ascii("endobj\n")
        }

        obj { writer.ascii("<< /Type /Catalog /Pages 2 0 R >>\n") }
        obj {
            val kids = pages.indices.joinToString(" ") { "${3 + 3 * it} 0 R" }
            writer.ascii("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\n")
        }
        for ((i, page) in pages.withIndex()) {
            val p = page.placement
            val content = "q ${num(p.width)} 0 0 ${num(p.height)} ${num(p.left)} ${num(p.pageHeight - p.top - p.height)} cm /Im0 Do Q\n"
            obj {
                writer.ascii(
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(p.pageWidth)} ${num(p.pageHeight)}] " +
                        "/Resources << /XObject << /Im0 ${5 + 3 * i} 0 R >> >> /Contents ${4 + 3 * i} 0 R >>\n",
                )
            }
            obj {
                writer.ascii("<< /Length ${content.length} >>\nstream\n")
                writer.ascii(content)
                writer.ascii("endstream\n")
            }
            obj {
                writer.ascii(
                    "<< /Type /XObject /Subtype /Image /Width ${page.pixelWidth} /Height ${page.pixelHeight} " +
                        "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${page.jpeg.size} >>\nstream\n",
                )
                writer.bytes(page.jpeg)
                writer.ascii("\nendstream\n")
            }
        }
        val xref = writer.count
        writer.ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) writer.ascii(String.format(Locale.ROOT, "%010d 00000 n \n", o))
        writer.ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    private fun num(v: Double): String = String.format(Locale.ROOT, "%.2f", v)

    private class Counting(private val out: OutputStream) {
        var count = 0L
            private set

        fun bytes(data: ByteArray) { out.write(data); count += data.size }

        fun ascii(text: String) = bytes(text.toByteArray(Charsets.ISO_8859_1))
    }
}
