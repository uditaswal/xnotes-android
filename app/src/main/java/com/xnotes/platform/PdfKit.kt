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

/**
 * A paragraph as the in-place editor overlays it. [rect] is `[x0, y0, x1, y1]` and each of
 * [baselines] the `[x, y]` where a visual row's baseline starts, all in PDF user space. [program]
 * is the kind of font program its first row embeds: "truetype", "opentype", "cff", "type1",
 * "type3" or "none". A [grouped] paragraph is inside grouped artwork; [index] then counts the
 * page's paragraphs once that artwork is prepared.
 */
data class PdfInlineBlock(
    val index: Int,
    val text: String,
    val rect: DoubleArray,
    val font: String,
    val resource: String,
    val size: Double,
    val bold: Boolean,
    val italic: Boolean,
    val color: DoubleArray,
    val rotation: Double,
    val invisible: Boolean,
    val baselines: List<DoubleArray>,
    val program: String,
    val grouped: Boolean,
)

/** A paragraph opened for typing. [fontCovers]: its own font program was written and draws every letter of it. */
data class PdfInlineOpened(val block: PdfInlineBlock, val fontWritten: Boolean, val fontCovers: Boolean)

/** Where a draft would go, as the rewrite lays it out; [draftRect] is null when it has no text left. */
data class PdfDraftLayout(val sourceRect: DoubleArray, val draftRect: DoubleArray?, val overflow: Boolean)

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

    /** Removes everything under [rects] on [page] in one edit. The next [save] rewrites the file. */
    fun redact(page: Int, rects: List<DoubleArray>): PdfRedacted {
        val json = JSONArray().apply { rects.forEach { put(JSONArray(it.toList())) } }.toString()
        val report = call { PdfKitNative.nativeRedact(it, page, json) } as JSONObject
        return PdfRedacted(report.getInt("marks"), report.getInt("pages"), report.getInt("glyphs"), report.getInt("images"), report.getInt("paths"), report.getInt("annotations"))
    }

    /** Inserts a blank page of [width] by [height] points before page [at]; the page count appends. */
    fun insertBlankPage(at: Int, width: Double, height: Double) {
        call { PdfKitNative.nativeInsertBlankPage(it, at, width, height) }
    }

    /** Applies [edits] as one document change. Each edit names the original paragraph. */
    fun searchReplace(edits: List<PdfSearchEdit>): PdfSearchReplaceReport {
        val json = JSONArray().apply {
            edits.forEach { edit ->
                put(JSONObject().apply {
                    put("page", edit.page)
                    put("block", edit.block.index)
                    put("grouped", edit.block.grouped)
                    put("text", edit.block.text)
                    put("rect", JSONArray(edit.block.rect.toList()))
                    put("replacement", edit.replacement)
                    put("count", edit.count)
                })
            }
        }.toString()
        val report = call { PdfKitNative.nativeSearchReplace(it, json) } as JSONObject
        val reasons = report.getJSONArray("reasons")
        return PdfSearchReplaceReport(report.getInt("replaced"), report.getInt("skipped"), (0 until reasons.length()).map { reasons.getString(it) })
    }

    /** The paragraphs of [page] the in-place editor can open, those inside grouped artwork last. */
    fun inlineBlocks(page: Int): List<PdfInlineBlock> =
        (call { PdfKitNative.nativeInlineBlocks(it, page) } as JSONArray).objects().map(::inlineBlock)

    /**
     * Opens paragraph [block] of [page] for typing: writes the page without that paragraph's
     * glyphs to [preview], for PDFium to draw beneath the field, and its font program to [font]
     * when Android can load it.
     */
    fun inlineOpen(page: Int, block: Int, grouped: Boolean, preview: java.io.File, font: java.io.File): PdfInlineOpened =
        (call { PdfKitNative.nativeInlineOpen(it, page, block, grouped, preview.path, font.path) } as JSONObject).let {
            PdfInlineOpened(inlineBlock(it.getJSONObject("block")), it.getBoolean("fontWritten"), it.getBoolean("fontCovers"))
        }

    /** Lays [text] out as the open paragraph without writing it. */
    fun inlineLayout(text: String, style: PdfTextStyle = PdfTextStyle()): PdfDraftLayout =
        (call { PdfKitNative.nativeInlineLayout(it, text, style.toJson()) } as JSONObject).let {
            PdfDraftLayout(
                it.getJSONArray("sourceRect").doubles(),
                if (it.isNull("draftRect")) null else it.getJSONArray("draftRect").doubles(),
                it.getBoolean("overflow"),
            )
        }

    /** Writes [text] as the open paragraph and closes it. Returns the face drawn in place of its own, when one was. */
    fun inlineCommit(text: String, style: PdfTextStyle = PdfTextStyle()): String? =
        (call { PdfKitNative.nativeInlineCommit(it, text, style.toJson()) } as JSONObject).let { if (it.isNull("substituted")) null else it.getString("substituted") }

    /** Closes the open paragraph without an edit. */
    fun inlineClose() {
        synchronized(lock) { if (handle != 0L) PdfKitNative.nativeInlineClose(handle) }
    }

    /**
     * The PDF with every edit applied, which the session then reads as its new original: the next
     * save appends one revision to exactly these bytes.
     */
    fun saveRebased(): ByteArray = synchronized(lock) { PdfKitNative.nativeSaveRebased(live()) } ?: throw PdfKitException("The PDF could not be saved.")

    /** Goes back one edit; false when there is none. */
    fun undo(): Boolean = synchronized(lock) { PdfKitNative.nativeUndo(live()) }

    /** Whether the current revision contains a redaction and requires a complete rewrite. */
    fun needsFullSave(): Boolean = synchronized(lock) { PdfKitNative.nativeNeedsFullSave(live()) }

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

private fun inlineBlock(o: JSONObject): PdfInlineBlock = PdfInlineBlock(
    index = o.getInt("index"), text = o.getString("text"), rect = o.getJSONArray("rect").doubles(),
    font = o.getString("font"), resource = o.getString("resource"), size = o.getDouble("size"),
    bold = o.getBoolean("bold"), italic = o.getBoolean("italic"), color = o.getJSONArray("color").doubles(),
    rotation = o.getDouble("rotation"), invisible = o.getBoolean("invisible"),
    baselines = o.getJSONArray("baselines").let { rows -> (0 until rows.length()).map { rows.getJSONArray(it).doubles() } },
    program = o.getString("program"), grouped = o.getBoolean("grouped"),
)

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

private fun JSONArray.doubles(): DoubleArray = DoubleArray(length()) { getDouble(it) }
