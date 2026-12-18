package com.xnotes.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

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
    private val dir = folder(context).apply { mkdirs() }

    /** True when the engine is built in and the models were packed into the app. */
    fun available(): Boolean = PdfKit.available && modelsPacked()

    private fun modelsPacked() = runCatching {
        context.assets.list("ocr")?.toList()?.containsAll(listOf("text-detection.rten", "text-recognition.rten")) == true
    }.getOrDefault(false)

    /** Words per page already read for [key], or null when no page has been read yet. Unread pages are empty. */
    fun cached(key: String): List<List<OcrWord>>? = load(key)?.first

    /** The pages (0-based) already read for [key]. */
    fun readPages(key: String): Set<Int> = load(key)?.second.orEmpty()

    private fun load(key: String): Pair<List<List<OcrWord>>, Set<Int>>? = synchronized(cacheLock) {
        if (purgingAll > 0 || key in blockedKeys) return@synchronized null
        val f = cacheFile(key)
        runCatching {
            val all = JSONArray(String(f.readFully(), Charsets.UTF_8))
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
     * read is kept, unless [keep] is false: the words of a password-protected or locked source stay
     * in memory only. Returns the words of every page, empty for those not read.
     */
    fun run(
        pdf: File,
        key: String,
        only: Set<Int>? = null,
        isCancelled: () -> Boolean = { false },
        keep: Boolean = true,
        sourceUri: String? = null,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): List<List<OcrWord>> {
        val (cacheVersion, epoch) = synchronized(cacheLock) {
            (if (key in blockedKeys || purgingAll > 0) -1L else cacheVersions[key] ?: 0L) to cacheEpoch
        }
        // Scan and the PDF editor use the same native engine. Keep model load, recognition and
        // unload under one lock so another caller cannot unload a model between pages.
        while (!isCancelled()) {
            if (!engineLock.tryLock(100, TimeUnit.MILLISECONDS)) continue
            try {
                return runLocked(pdf, key, only, isCancelled, keep, sourceUri, cacheVersion, epoch, progress)
            } finally {
                engineLock.unlock()
            }
        }
        return cached(key).orEmpty()
    }

    private fun runLocked(
        pdf: File,
        key: String,
        only: Set<Int>?,
        isCancelled: () -> Boolean,
        keep: Boolean,
        sourceUri: String?,
        cacheVersion: Long,
        epoch: Long,
        progress: (Int, Int) -> Unit,
    ): List<List<OcrWord>> {
        val before = load(key)
        val done = before?.second.orEmpty()
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = renderer.pageCount
                val pages = MutableList(count) { if (it in done) before?.first?.getOrNull(it) else null }
                val todo = (0 until count).filter { (only == null || it in only) && it !in done }
                if (todo.isEmpty() || isCancelled()) return pages.map { it.orEmpty() }

                val det = context.assets.open("ocr/text-detection.rten").use { it.readBytes() }
                val rec = context.assets.open("ocr/text-recognition.rten").use { it.readBytes() }
                val loaded = JSONObject(PdfKitNative.nativeOcrLoad(det, rec))
                check(loaded.has("ok")) { loaded.optString("error", "OCR models would not load") }
                var completed = 0
                try {
                    for (i in todo) {
                        if (isCancelled()) break
                        progress(completed, todo.size)
                        pages[i] = readPage(renderer, i)
                        completed++
                    }
                    if (!isCancelled()) progress(completed, todo.size)
                } finally {
                    PdfKitNative.nativeOcrUnload()
                    if (completed > 0 && keep) writeCache(key, pages, sourceUri, cacheVersion, epoch)
                }
                return pages.map { it.orEmpty() }
            }
        }
    }

    /** Drops the words kept for [key] and prevents an in-flight OCR run from restoring them. */
    fun forget(key: String) = synchronized(cacheLock) {
        cacheVersions[key] = Math.incrementExact(cacheVersions[key] ?: 0L)
        cacheFile(key).delete()
    }

    private fun cacheFile(key: String) = AtomicFile(File(dir, "$key.json"))

    private fun writeCache(
        key: String, pages: List<List<OcrWord>?>, sourceUri: String?, version: Long, epoch: Long,
    ) = synchronized(cacheLock) {
        if (purgingAll > 0 || epoch != cacheEpoch || key in blockedKeys || version != (cacheVersions[key] ?: 0L) ||
            sourceUri != null && (PdfExports.keyOf(sourceUri) in blockedUris ||
                VaultFiles.isSealed(context.contentResolver, sourceUri) != false)
        ) return@synchronized
        if (sourceUri != null) {
            val prefs = context.getSharedPreferences("ocr_sources", Context.MODE_PRIVATE)
            val identity = PdfExports.keyOf(sourceUri)
            val keys = prefs.getStringSet(identity, emptySet()).orEmpty() + key
            check(prefs.edit().putStringSet(identity, keys).commit()) { "Cannot record the OCR source." }
        }
        val cache = cacheFile(key)
        val bytes = toJson(pages).toString().toByteArray(Charsets.UTF_8)
        val out = cache.startWrite()
        try {
            out.write(bytes)
            cache.finishWrite(out)
        } catch (error: Throwable) {
            cache.failWrite(out)
            throw error
        }
    }

    private fun readPage(renderer: PdfRenderer, index: Int): List<OcrWord> = renderer.openPage(index).use { page ->
        val scale = minOf(DPI / 72f, MAX_SIDE / maxOf(page.width, page.height).toFloat())
        val w = (page.width * scale).toInt().coerceAtLeast(1)
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rgba = try {
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            ByteBuffer.allocate(w * h * 4).also { bmp.copyPixelsToBuffer(it) }.array()
        } finally {
            bmp.recycle()
        }
        val answer = JSONObject(PdfKitNative.nativeOcrPage(rgba, w, h))
        check(!answer.has("error")) { answer.getString("error") }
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

    companion object {
        /** Where the words are kept: private, and left out of backups, since they are a document's text. */
        fun folder(context: Context): File = File(context.noBackupFilesDir, "ocr")

        private val engineLock = ReentrantLock()
        private val cacheLock = Any()
        private var cacheEpoch = 0L
        private var purgingAll = 0

        /**
         * Removes legacy OCR caches whose source was never recorded. An embedded
         * PDF can have a different hash from its containing document.
         */
        internal fun <T> withoutLegacyCache(context: Context, write: () -> T): T {
            synchronized(cacheLock) {
                cacheEpoch = Math.incrementExact(cacheEpoch)
                purgingAll++
                try {
                    val dir = folder(context)
                    if (dir.exists()) {
                        val files = checkNotNull(dir.listFiles()) { "Cannot inspect the OCR cache." }
                        for (file in files) check(file.delete()) { "Cannot remove the OCR cache." }
                    }
                } catch (error: Throwable) {
                    purgingAll--
                    throw error
                }
            }
            try {
                return write()
            } finally {
                synchronized(cacheLock) { purgingAll-- }
            }
        }
        private val blockedKeys = mutableMapOf<String, Int>()
        private val cacheVersions = mutableMapOf<String, Long>()
        private val blockedUris = mutableSetOf<String>()

        /**
         * Removes words for the provider PDF and its embedded source, including
         * keys recorded by earlier OCR runs. In-flight OCR cannot republish them.
         */
        internal fun <T> withoutSourceCache(context: Context, uri: String, hashes: Set<String>, write: () -> T): T {
            val identity = PdfExports.keyOf(uri)
            val prefs = context.getSharedPreferences("ocr_sources", Context.MODE_PRIVATE)
            val keys = synchronized(cacheLock) {
                check(blockedUris.add(identity)) { "The PDF OCR cache is already being cleared." }
                val all = hashes + prefs.getStringSet(identity, emptySet()).orEmpty()
                for (key in all) {
                    blockedKeys[key] = (blockedKeys[key] ?: 0) + 1
                    cacheVersions[key] = Math.incrementExact(cacheVersions[key] ?: 0L)
                }
                all
            }
            fun purge() {
                synchronized(cacheLock) {
                    val dir = folder(context)
                    for (key in keys) {
                        check(key.matches(Regex("[0-9a-f]{64}"))) { "Invalid OCR cache key." }
                        val file = File(dir, "$key.json")
                        AtomicFile(file).delete()
                        check(listOf(file, File(file.path + ".bak"), File(file.path + ".new")).none { it.exists() }) {
                            "Cannot remove the PDF OCR cache."
                        }
                    }
                }
            }
            try {
                purge()
                val result = write()
                purge()
                synchronized(cacheLock) {
                    check(prefs.edit().remove(identity).commit()) { "Cannot remove the OCR source record." }
                }
                return result
            } finally {
                synchronized(cacheLock) {
                    blockedUris.remove(identity)
                    for (key in keys) {
                        val count = checkNotNull(blockedKeys[key])
                        if (count == 1) blockedKeys.remove(key) else blockedKeys[key] = count - 1
                    }
                }
            }
        }

        private const val DPI = 200f
        private const val MAX_SIDE = 4000f
    }
}
