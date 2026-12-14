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

    /** Words per page already read for [key], or null when no page has been read yet. Unread pages are empty. */
    fun cached(key: String): List<List<OcrWord>>? = load(key)?.first

    /** The pages (0-based) already read for [key]. */
    fun readPages(key: String): Set<Int> = load(key)?.second.orEmpty()

    private fun load(key: String): Pair<List<List<OcrWord>>, Set<Int>>? {
        val f = File(dir, "$key.json").takeIf { it.isFile } ?: return null
        return runCatching {
            val all = JSONArray(f.readText())
            val done = HashSet<Int>()
            val pages = (0 until all.length()).map { i ->
                val a = all.optJSONArray(i) ?: return@map emptyList<OcrWord>()
                done += i
                (0 until a.length()).map { k ->
                    val w = a.getJSONArray(k)
                    OcrWord(w.getString(0), w.getDouble(1).toFloat(), w.getDouble(2).toFloat(), w.getDouble(3).toFloat(), w.getDouble(4).toFloat())
                }
            }
            pages to done
        }.getOrNull()
    }

    /**
     * Read the pages of [pdf] named by [only] (every page when null) that are not read yet,
     * reporting progress as pages done of pages to do. Runs on the caller's thread, so call it from
     * a background dispatcher. Stops after the current page once [isCancelled] says so; what was
     * read is kept. Returns the words of every page, empty for those not read.
     */
    fun run(
        pdf: File,
        key: String,
        only: Set<Int>? = null,
        isCancelled: () -> Boolean = { false },
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): List<List<OcrWord>> {
        val before = load(key)
        val done = before?.second.orEmpty()
        val det = context.assets.open("ocr/text-detection.rten").use { it.readBytes() }
        val rec = context.assets.open("ocr/text-recognition.rten").use { it.readBytes() }
        check(JSONObject(PdfKitNative.nativeOcrLoad(det, rec)).has("ok")) { "OCR models would not load" }
        try {
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val count = renderer.pageCount
                    val pages = ArrayList<List<OcrWord>?>(count)
                    for (i in 0 until count) pages.add(if (i in done) before?.first?.getOrNull(i) else null)
                    val todo = (0 until count).filter { (only == null || it in only) && it !in done }
                    try {
                        for ((n, i) in todo.withIndex()) {
                            if (isCancelled()) break
                            progress(n, todo.size)
                            pages[i] = readPage(renderer, i)
                        }
                        if (!isCancelled()) progress(todo.size, todo.size)
                    } finally {
                        if (todo.isNotEmpty()) File(dir, "$key.json").writeText(toJson(pages).toString())
                    }
                    return pages.map { it.orEmpty() }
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

    private fun toJson(pages: List<List<OcrWord>?>) = JSONArray().also { all ->
        for (p in pages) all.put(if (p == null) JSONObject.NULL else JSONArray().also { a ->
            for (w in p) a.put(JSONArray(listOf(w.text, w.left, w.top, w.right, w.bottom)))
        })
    }

    /** The plain text of every page, one string per page, for the search index. */
    fun pageText(pages: List<List<OcrWord>>): List<String> = pages.map { p -> p.joinToString(" ") { it.text } }

    private companion object {
        const val DPI = 200f
        const val MAX_SIDE = 4000f
    }
}
