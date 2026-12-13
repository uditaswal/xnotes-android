package com.xnotes.platform

import org.json.JSONArray
import org.json.JSONObject

/** A paragraph of a PDF page that can be rewritten. [rect] is `[x0, y0, x1, y1]` in PDF user space (origin bottom left). */
data class PdfBlock(
    val index: Int,
    val text: String,
    val rect: DoubleArray,
    val font: String,
    val size: Double,
    val bold: Boolean,
    val italic: Boolean,
    val color: DoubleArray,
    val rotation: Double,
    /** Invisible text, such as an OCR layer over a scan. */
    val invisible: Boolean,
)

/** The formatting a rewrite changes; a null leaves the paragraph's own. */
data class PdfTextStyle(
    val size: Double? = null,
    val color: DoubleArray? = null,
    val bold: Boolean? = null,
    val underline: Boolean? = null,
    val font: String? = null,
    /** "left", "center", "right" or "justify". */
    val align: String? = null,
    val lineSpacing: Double? = null,
) {
    fun toJson(): String = JSONObject().apply {
        size?.let { put("size", it) }
        color?.let { put("color", JSONArray(it.toList())) }
        bold?.let { put("bold", it) }
        underline?.let { put("underline", it) }
        font?.let { put("font", it) }
        align?.let { put("align", it) }
        lineSpacing?.let { put("lineSpacing", it) }
    }.toString()
}

/** A face a page can be edited in. [choiceOnly] faces are offered as replacements, not already on the page. */
data class PdfFont(val resource: String, val face: String, val choiceOnly: Boolean)

/** What applying redactions removed for good. */
data class PdfRedacted(val marks: Int, val pages: Int, val glyphs: Int, val images: Int, val paths: Int, val annotations: Int)

/** The Rust engine refused or failed an operation; [message] is fit to show. */
class PdfKitException(message: String) : Exception(message)

/**
 * One PDF open for editing in the Rust engine: it rewrites a page's own text in the original fonts
 * (completing subset fonts from a full face), redacts for real, and inserts pages. The document
 * is changed in memory and undoable until [save] returns the bytes; the caller writes them over
 * the note's PDF and has PDFium open it again.
 *
 * Calls block, so keep them off the main thread. They are serialised per session, so two
 * threads cannot enter the engine at once.
 */
class PdfKit private constructor(private var handle: Long, val pageCount: Int) : AutoCloseable {
    private val lock = Any()

    /** The paragraphs of [page] (0-based). */
    fun blocks(page: Int): List<PdfBlock> = call { PdfKitNative.nativeBlocks(it, page) }.let { arr ->
        (arr as JSONArray).objects().map { o ->
            PdfBlock(
                index = o.getInt("index"), text = o.getString("text"), rect = o.getJSONArray("rect").doubles(),
                font = o.getString("font"), size = o.getDouble("size"), bold = o.getBoolean("bold"),
                italic = o.getBoolean("italic"), color = o.getJSONArray("color").doubles(),
                rotation = o.getDouble("rotation"), invisible = o.getBoolean("invisible"),
            )
        }
    }

    /** Rewrites paragraph [block] of [page] as [text]. Returns the face drawn in place of the paragraph's own, when it could not show the text. */
    fun edit(page: Int, block: Int, text: String, style: PdfTextStyle = PdfTextStyle()): String? =
        (call { PdfKitNative.nativeEdit(it, page, block, text, style.toJson()) } as JSONObject).let { if (it.isNull("substituted")) null else it.getString("substituted") }

    fun fonts(page: Int): List<PdfFont> = (call { PdfKitNative.nativeFonts(it, page) } as JSONArray).objects()
        .map { PdfFont(it.getString("resource"), it.getString("face"), it.getBoolean("choice_only")) }

    /** Adds a complete `.ttf`/`.otf` face for [page]; returns its font resource. */
    fun addFont(page: Int, bytes: ByteArray): String = call { PdfKitNative.nativeAddFont(it, page, bytes) } as String

    /** Marks [rects] on [page] for redaction. Nothing is removed until [applyRedactions]. */
    fun markRedaction(page: Int, rects: List<DoubleArray>) {
        val json = JSONArray().apply { rects.forEach { put(JSONArray(it.toList())) } }.toString()
        call { PdfKitNative.nativeMarkRedaction(it, page, json) }
    }

    /** Removes for good everything under the marks. The next [save] rewrites the whole file. */
    fun applyRedactions(): PdfRedacted = (call { PdfKitNative.nativeApplyRedactions(it) } as JSONObject).let {
        PdfRedacted(it.getInt("marks"), it.getInt("pages"), it.getInt("glyphs"), it.getInt("images"), it.getInt("paths"), it.getInt("annotations"))
    }

    /** Inserts a blank page of [width] by [height] points before page [at]; the page count appends. */
    fun insertBlankPage(at: Int, width: Double, height: Double) {
        call { PdfKitNative.nativeInsertBlankPage(it, at, width, height) }
    }

    /** Goes back one edit; false when there is none. */
    fun undo(): Boolean = synchronized(lock) { PdfKitNative.nativeUndo(live()) }

    /** The PDF with every edit applied. */
    fun save(): ByteArray = synchronized(lock) { PdfKitNative.nativeSave(live()) } ?: throw PdfKitException("The PDF could not be saved.")

    override fun close() {
        synchronized(lock) {
            if (handle != 0L) PdfKitNative.nativeClose(handle)
            handle = 0L
        }
    }

    private fun live(): Long = handle.also { if (it == 0L) throw PdfKitException("The document is closed.") }

    /** Runs [block] on the open session and unwraps its `{"ok"}` answer. */
    private fun call(block: (Long) -> String): Any? = synchronized(lock) { unwrap(block(live())) }

    companion object {
        /** Whether the engine's library is in this build. */
        val available: Boolean get() = PdfKitNative.loaded

        /** Opens [bytes] for editing; throws [PdfKitException] when they are not a PDF the engine reads. */
        fun open(bytes: ByteArray): PdfKit {
            if (!PdfKitNative.loaded) throw PdfKitException("PDF editing is not available in this build.")
            val out = LongArray(1)
            val pages = unwrap(PdfKitNative.nativeOpen(bytes, out)) as Int
            return PdfKit(out[0], pages)
        }

        private fun unwrap(json: String): Any? {
            val answer = JSONObject(json)
            if (answer.has("error")) throw PdfKitException(answer.getString("error"))
            return answer.opt("ok").takeIf { it != JSONObject.NULL }
        }
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

private fun JSONArray.doubles(): DoubleArray = DoubleArray(length()) { getDouble(it) }
