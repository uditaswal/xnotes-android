package com.xnotes.platform

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.OutputStream

/**
 * Several shared pictures as one PDF, a page each, in the order they arrived. Pages keep the
 * picture's shape on an A4-sized sheet (turned sideways for a wide picture), with a small margin.
 */
internal object InboxImagePdf {
    private const val LONG = 842
    private const val SHORT = 595
    private const val MARGIN = 18f
    private const val MAX_PIXELS = 2200

    /** Writes the picture [files] to [out]; returns how many pages it made. Call off the UI thread. */
    fun write(files: List<File>, out: OutputStream): Int {
        val pdf = PdfDocument()
        var pages = 0
        try {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            for (file in files) {
                val bitmap = load(file) ?: continue
                try {
                    val wide = bitmap.width > bitmap.height
                    val width = if (wide) LONG else SHORT
                    val height = if (wide) SHORT else LONG
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, ++pages).create())
                    val box = minOf((width - 2 * MARGIN) / bitmap.width, (height - 2 * MARGIN) / bitmap.height)
                    val w = bitmap.width * box
                    val h = bitmap.height * box
                    val left = (width - w) / 2f
                    val top = (height - h) / 2f
                    val matrix = Matrix().apply { postScale(box, box); postTranslate(left, top) }
                    page.canvas.drawBitmap(bitmap, matrix, paint)
                    pdf.finishPage(page)
                } finally {
                    bitmap.recycle()
                }
            }
            check(pages > 0) { "No readable pictures" }
            pdf.writeTo(out)
        } finally {
            pdf.close()
        }
        return pages
    }

    private fun load(file: File): Bitmap? {
        val decoded = ImageDecoder.decodeSampledFile(file.path, MAX_PIXELS, MAX_PIXELS) ?: return null
        val turn = ImageDecoder.exifTurn(file.path)
        if (turn == 0) return decoded
        val turned = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        if (turned !== decoded) decoded.recycle()
        return turned
    }
}
