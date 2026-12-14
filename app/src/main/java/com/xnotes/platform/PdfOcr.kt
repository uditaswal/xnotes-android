package com.xnotes.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer

/** One recognised word: its text and box in page points (72 per inch), top-left origin. */
data class OcrWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Reads the text of a scanned PDF so it can be searched.
 *
 * Pages are drawn with the framework's [PdfRenderer] at about 200 dpi and handed to the Rust
 * recogniser, whose two models are loaded from assets for the run and dropped after it. The words
 * go in a sidecar next to the app's own files, keyed by the PDF's content hash, so the PDF itself
 * stays byte-for-byte as the user had it and nothing is read twice.
 */
class PdfOcr(private val context: Context) {
    private val dir = File(context.filesDir, "ocr").apply { mkdirs() }

    /** True when the engine is built in and the models were packed into the app. */
    fun available(): Boolean = PdfKit.available && modelsPacked()

    private fun modelsPacked() = runCatching {
        context.assets.list("ocr")?.toList()?.containsAll(listOf("text-detection.rten", "text-recognition.rten")) == true
    }.getOrDefault(false)

    /** Words per page already read for [key], or null when the PDF has not been read yet. */
    fun cached(key: String): List<List<OcrWord>>? {
        val f = File(dir, "$key.json").takeIf { it.isFile } ?: return null
        return runCatching { parse(JSONArray(f.readText())) }.getOrNull()
    }

    /**
     * Read every page of [pdf], reporting progress as pages done of total. Runs on the caller's
     * thread, so call it from a background dispatcher. Returns the words per page.
     */
    fun run(pdf: File, key: String, progress: (Int, Int) -> Unit = { _, _ -> }): List<List<OcrWord>> {
        cached(key)?.let { return it }
        val det = context.assets.open("ocr/text-detection.rten").use { it.readBytes() }
        val rec = context.assets.open("ocr/text-recognition.rten").use { it.readBytes() }
        check(JSONObject(PdfKitNative.nativeOcrLoad(det, rec)).has("ok")) { "OCR models would not load" }
        try {
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val pages = ArrayList<List<OcrWord>>()
                    for (i in 0 until renderer.pageCount) {
                        progress(i, renderer.pageCount)
                        pages.add(readPage(renderer, i))
                    }
                    progress(renderer.pageCount, renderer.pageCount)
                    File(dir, "$key.json").writeText(toJson(pages).toString())
                    return pages
                }
            }
        } finally {
            PdfKitNative.nativeOcrUnload()
        }
    }

    private fun readPage(renderer: PdfRenderer, index: Int): List<OcrWord> = renderer.openPage(index).use { page ->
        val scale = minOf(DPI / 72f, MAX_SIDE / maxOf(page.width, page.height).toFloat())
        val w = (page.width * scale).toInt().coerceAtLeast(1)
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
        val buf = ByteBuffer.allocate(w * h * 4)
        bmp.copyPixelsToBuffer(buf)
        bmp.recycle()
        val answer = JSONObject(PdfKitNative.nativeOcrPage(buf.array(), w, h))
        if (answer.has("error")) return@use emptyList()
        val lines = answer.getJSONArray("ok")
        val out = ArrayList<OcrWord>()
        for (l in 0 until lines.length()) {
            val words = lines.getJSONArray(l)
            for (k in 0 until words.length()) {
                val o = words.getJSONObject(k)
                val r = o.getJSONArray("rect")
                out.add(OcrWord(o.getString("text"), r.getDouble(0).toFloat() / scale, r.getDouble(1).toFloat() / scale, r.getDouble(2).toFloat() / scale, r.getDouble(3).toFloat() / scale))
            }
        }
        out
    }

    private fun toJson(pages: List<List<OcrWord>>) = JSONArray().also { all ->
        for (p in pages) all.put(JSONArray().also { a ->
            for (w in p) a.put(JSONArray(listOf(w.text, w.left, w.top, w.right, w.bottom)))
        })
    }

    private fun parse(all: JSONArray): List<List<OcrWord>> = (0 until all.length()).map { i ->
        val a = all.getJSONArray(i)
        (0 until a.length()).map { k ->
            val w = a.getJSONArray(k)
            OcrWord(w.getString(0), w.getDouble(1).toFloat(), w.getDouble(2).toFloat(), w.getDouble(3).toFloat(), w.getDouble(4).toFloat())
        }
    }

    /** The plain text of every page, one string per page, for the search index. */
    fun pageText(pages: List<List<OcrWord>>): List<String> = pages.map { p -> p.joinToString(" ") { it.text } }

    private companion object {
        const val DPI = 200f
        const val MAX_SIDE = 4000f
    }
}
