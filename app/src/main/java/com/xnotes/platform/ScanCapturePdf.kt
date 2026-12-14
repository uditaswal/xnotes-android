package com.xnotes.platform

import android.content.Context
import android.net.Uri
import com.xnotes.core.scan.ScanDraft
import com.xnotes.core.scan.ScanLayout
import com.xnotes.core.scan.ScanPaper
import com.xnotes.core.scan.ScanPdfPage
import com.xnotes.core.scan.ScanPdfWriter
import com.xnotes.core.scan.ScanQuality
import java.io.File

/** Turns a finished scan into a PDF file and files it in a folder. Call off the UI thread. */
internal object ScanCapturePdf {
    /**
     * Renders every page of [draft] at [quality], sets each on [paper] and writes them to [out] as a
     * JPEG-per-page PDF. [progress] gets pages done of pages to do. Returns the page count; throws
     * when a picture cannot be read.
     */
    fun build(draft: ScanDraft, paper: ScanPaper, quality: ScanQuality, out: File, progress: (Int, Int) -> Unit = { _, _ -> }): Int {
        require(draft.pages.isNotEmpty()) { "Nothing to scan" }
        val pages = ArrayList<ScanPdfPage>()
        for ((n, page) in draft.pages.withIndex()) {
            progress(n, draft.pages.size)
            val rendered = renderPage(File(page.file), page.corners, page.filter, page.turns, quality)
            val placement = ScanLayout.place(rendered.width, rendered.height, paper)
            pages.add(ScanPdfPage(ScanCaptureImage.jpeg(rendered, quality.jpeg), rendered.width, rendered.height, placement))
        }
        out.outputStream().buffered().use { ScanPdfWriter.write(pages, it) }
        progress(draft.pages.size, draft.pages.size)
        return pages.size
    }

    private fun renderPage(file: File, corners: com.xnotes.core.scan.ScanQuad, filter: com.xnotes.core.scan.ScanFilter, turns: Int, quality: ScanQuality) =
        ScanCaptureImage.render(
            checkNotNull(ScanCaptureImage.load(file, ScanCapture.WORK_SIDE)) { "Could not read a scanned picture" },
            corners, filter, turns, quality.maxSide,
        )

    /** Files the PDF at [pdf] as a note named [title] in [parent] of [tree]; its address. */
    fun save(context: Context, tree: String, parent: String, title: String, pdf: File): Uri =
        OfficeFiles(context).create(tree, parent, title, OfficeFormat.PDF) { out -> pdf.inputStream().use { it.copyTo(out) } }

    /** A scratch file for a PDF under construction, in the cache the scan already uses. */
    fun scratch(context: Context): File =
        File.createTempFile("scan-", ".pdf", File(context.cacheDir, "camera/scan").apply { mkdirs() })
}
