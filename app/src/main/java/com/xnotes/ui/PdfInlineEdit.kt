package com.xnotes.ui

import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.xnotes.R
import com.xnotes.canvas.PdfInlineEditCommand
import com.xnotes.canvas.PdfInlineEditGeometry
import com.xnotes.canvas.PdfInlineEditLayout
import com.xnotes.canvas.PdfPageFilter
import com.xnotes.canvas.PdfRevisionFile
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.Command
import com.xnotes.core.model.Page
import com.xnotes.core.model.displayPoint
import com.xnotes.core.model.sourcePoint
import com.xnotes.core.pdf.PdfPageGeometry
import com.xnotes.core.tools.Tool
import com.xnotes.platform.PdfDraftLayout
import com.xnotes.platform.PdfInlineBlock
import com.xnotes.platform.PdfKit
import com.xnotes.platform.PdfKitException
import com.xnotes.platform.PdfKitLimits
import com.xnotes.platform.PdfSource
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A PDF file as it stands on disk: rewritten, replaced or cut back, it reads differently. */
internal data class PdfFileStamp(val length: Long, val modified: Long) {
    companion object {
        fun of(file: File) = PdfFileStamp(file.length(), file.lastModified())
    }
}

/** The paragraph open for typing in place, and what the editor draws it with. */
internal class PdfInlineOpen(
    val page: Page,
    val key: Int,
    val pdfFile: File,
    /** The PDF as it was when the paragraph opened: a commit refuses if it changed since. */
    val stamp: PdfFileStamp,
    val block: PdfInlineBlock,
    val pdfGeometry: PdfPageGeometry,
    /** The page without this paragraph's glyphs, drawn beneath the field. */
    val preview: PdfSource,
    val previewFile: File,
    val fontFile: File,
    /** The paragraph's own face when Android draws all its letters in it; null when a similar face stands in. */
    val typeface: Typeface?,
    /** Where the tap landed, in user space: the caret goes there. */
    val tap: Pt,
) {
    @Volatile var closed = false
}

/**
 * Editing a PDF's own text in place, on the page, for one editor. With the Text tool, a tap on a
 * paragraph of a PDF page opens it ([tap]): the Rust engine ([PdfKit]) writes the page without that
 * paragraph's glyphs, which PDFium draws beneath a text field set in the paragraph's own font, size,
 * colour and line spacing, so what the field shows is what the page will. Each keystroke lays the
 * draft out with the engine's rewrite ([measure]), and Done ([commit]) writes it into the PDF as one
 * incremental revision and one undo step ([PdfInlineEditCommand]).
 *
 * The engine work runs on one thread of its own, in order. The engine session and a PDFium source
 * for the page geometry stay open while the Text tool is armed on a PDF note, so a tap is answered
 * from the paragraphs already read ([prefetch]); [release] closes them.
 */
internal class PdfInlineEditSession(private val editor: Editor) {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "pdf-inline-edit").apply { isDaemon = true } }
    private val engine = thread.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // The engine thread's own.
    private var kit: PdfKit? = null
    private var kitFile: File? = null
    private var kitStamp: PdfFileStamp? = null
    private var source: PdfSource? = null
    private var paragraphOpen = false

    /** A page's paragraphs as read from the PDF at [stamp], and its display map. Main thread. */
    private class Listing(val file: File, val stamp: PdfFileStamp, val blocks: List<PdfInlineBlock>, val geometry: PdfPageGeometry)

    private val listings = HashMap<Int, Listing>()
    private val loading = HashSet<Int>()

    /** Pages the engine could not read, by key, with the PDF as it stood: their taps make text boxes. */
    private val unreadable = HashMap<Int, PdfFileStamp>()

    /** A tap on a page whose paragraphs were still being read: answered once they are. */
    private var waiting: Pair<Page, Pt>? = null

    var open by mutableStateOf<PdfInlineOpen?>(null)
        private set

    /** The text being typed, with its caret. */
    var value by mutableStateOf(TextFieldValue(""))

    /** Where the engine would put the draft, as of the last keystroke it measured. */
    var draft by mutableStateOf<PdfDraftLayout?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    private fun enabled(): Boolean = PdfKit.available && !editor.readOnly

    private fun string(id: Int, vararg args: Any): String = editor.appContext.getString(id, *args)

    // --- reading the page ---

    /** Reads the paragraphs of the note pages around [pageIndex] ahead of a tap. */
    fun prefetch(pageIndex: Int) {
        if (!enabled()) return
        val doc = editor.state.document
        val file = doc.pdfFile ?: return
        for (i in pageIndex - 1..pageIndex + 1) doc.pages.getOrNull(i)?.let { read(file, it) }
    }

    private fun fresh(key: Int, file: File): Listing? =
        listings[key]?.takeIf { it.file == file && it.stamp == PdfFileStamp.of(file) }

    private fun read(file: File, page: Page) {
        val key = page.pdfKey ?: return
        val index = page.pdfPage ?: return
        if (fresh(key, file) != null || !loading.add(key)) return
        scope.launch {
            val listing = withContext(engine) {
                runCatching {
                    val stamp = ensureKit(file)
                    val geometry = source?.pageGeometry(key) ?: throw PdfKitException(string(R.string.pdf_inline_failed))
                    Listing(file, stamp, checkNotNull(kit).inlineBlocks(index), geometry)
                }.getOrNull()
            }
            loading.remove(key)
            if (listing != null && editor.state.document.pdfFile == file) listings[key] = listing
            if (listing == null) unreadable[key] = PdfFileStamp.of(file)
            val (tapped, at) = waiting ?: return@launch
            if (tapped !== page) return@launch
            waiting = null
            if (listing != null && !hit(page, listing, at)) {
                editor.message = string(if (listing.blocks.isEmpty()) R.string.pdf_inline_scan_page else R.string.pdf_inline_no_text)
            }
        }
    }

    /** Opens the engine on [file] as it now stands, unless it already is. Engine thread. */
    private fun ensureKit(file: File): PdfFileStamp {
        val stamp = PdfFileStamp.of(file)
        if (kit != null && kitFile == file && kitStamp == stamp) return stamp
        releaseEngine()
        kit = PdfKit.open(PdfKitLimits.read(file, editor.appContext))
        source = PdfSource.open(file)
        kitFile = file
        kitStamp = stamp
        return stamp
    }

    private fun releaseEngine() {
        runCatching { kit?.close() }
        runCatching { source?.close() }
        kit = null
        source = null
        kitFile = null
        kitStamp = null
        paragraphOpen = false
    }

    // --- a tap ---

    /**
     * A tap with the Text tool at [local] (page pixels) on note page [pageIndex]. True when it was
     * on the PDF's own text, which then opens for typing; false leaves the tap to make a text box.
     * A tap on a page still being read waits for it, and is taken.
     */
    fun tap(pageIndex: Int, local: Pt): Boolean {
        if (!enabled()) return false
        // A paragraph opening or being written takes the tap, so it makes no box meanwhile.
        if (open != null || busy) return true
        val doc = editor.state.document
        val file = doc.pdfFile ?: return false
        val page = doc.pages.getOrNull(pageIndex) ?: return false
        val key = page.pdfKey ?: return false
        val listing = fresh(key, file)
        if (listing == null && unreadable[key] == PdfFileStamp.of(file)) return false
        if (listing == null) {
            waiting = page to local
            read(file, page)
            return true
        }
        return hit(page, listing, local)
    }

    private fun hit(page: Page, listing: Listing, local: Pt): Boolean {
        val user = geometry(page, listing.geometry).userOfPage(local) ?: return false
        val state = editor.state
        val slop = TAP_SLOP_DP * state.devicePxPerDp / state.zoom.coerceAtLeast(0.01) / pxPerPt()
        val i = PdfInlineEditLayout.pick(listing.blocks.map { it.rect }, user, slop)
        if (i < 0) return false
        val block = listing.blocks[i]
        begin(page, listing, block, user)
        return true
    }

    private fun pxPerPt(): Double = editor.state.document.dpi / 72.0

    /** [page]'s page-pixel to view-pixel map as the canvas now draws it. */
    fun pageToView(page: Page): Affine {
        val state = editor.state
        val pi = state.document.pages.indexOfFirst { it === page }
        if (pi < 0 || pi >= state.pageRects.size) return Affine.IDENTITY
        fun at(x: Double, y: Double) = state.contentToViewport(state.fromPageSpace(pi, Pt(x, y)))
        return PdfInlineEditGeometry.pageToView(at(0.0, 0.0), at(1.0, 0.0), at(0.0, 1.0))
    }

    /** [page]'s geometry from user space to the view, through [pdf], its display map. */
    fun geometry(page: Page, pdf: PdfPageGeometry, toView: Affine = pageToView(page)): PdfInlineEditGeometry =
        PdfInlineEditGeometry(pdf, pxPerPt(), toView, { page.displayPoint(it) }, { page.sourcePoint(it) })

    // --- opening, typing, committing ---

    private fun begin(page: Page, listing: Listing, block: PdfInlineBlock, tap: Pt) {
        val index = page.pdfPage ?: return
        val key = page.pdfKey ?: return
        val cache = editor.appContext.cacheDir
        busy = true
        scope.launch {
            val result = withContext(engine) {
                runCatching {
                    if (ensureKit(listing.file) != listing.stamp) throw PdfKitException(string(R.string.pdf_inline_changed))
                    val kit = checkNotNull(kit)
                    val previewFile = File.createTempFile("inline-", ".pdf", cache)
                    val fontFile = File.createTempFile("inline-", ".font", cache)
                    try {
                        val opened = kit.inlineOpen(index, block.index, block.grouped, previewFile, fontFile)
                        paragraphOpen = true
                        val preview = PdfSource.open(previewFile)
                        val pdf = preview.pageGeometry(key) ?: listing.geometry
                        val face = if (opened.fontCovers) runCatching { Typeface.Builder(fontFile).build() }.getOrNull() else null
                        PdfInlineOpen(page, key, listing.file, listing.stamp, opened.block, pdf, preview, previewFile, fontFile, face, tap)
                    } catch (e: Throwable) {
                        runCatching { kit.inlineClose() }
                        paragraphOpen = false
                        previewFile.delete()
                        fontFile.delete()
                        throw e
                    }
                }
            }
            busy = false
            result.onSuccess {
                value = TextFieldValue(it.block.text, TextRange(it.block.text.length))
                draft = null
                open = it
            }.onFailure { editor.message = it.message ?: string(R.string.pdf_inline_failed) }
        }
    }

    /** Lays [text] out as the open paragraph [o] off the main thread, and shows where it would go; a draft the engine refuses leaves the last one. */
    suspend fun measure(o: PdfInlineOpen, text: String) {
        val layout = withContext(engine) { if (o.closed) null else runCatching { kit?.inlineLayout(text) }.getOrNull() }
        if (open === o && layout != null) draft = layout
    }

    /** The part of the textless page in display points [region], drawn at [pxPerPt] for the view. Null when it does not draw. */
    suspend fun renderPatch(o: PdfInlineOpen, region: Rect, pxPerPt: Double): Bitmap? = withContext(engine) {
        if (o.closed) return@withContext null
        val left = (region.left * pxPerPt).roundToInt()
        val top = (region.top * pxPerPt).roundToInt()
        val w = (region.w * pxPerPt).roundToInt().coerceAtLeast(1)
        val h = (region.h * pxPerPt).roundToInt().coerceAtLeast(1)
        runCatching { o.preview.renderRegion(o.key, pxPerPt, left, top, w, h, pageFilter(), o.page.markups)?.bitmap }.getOrNull()
    }

    /** The note's PDF colour filter, so the patch looks like the page around it. */
    fun pageFilter(): PdfPageFilter {
        val vs = editor.viewSettings
        return PdfPageFilter.of(vs.contrast, vs.invert, vs.brightness, vs.sepia, vs.multiply, vs.screen, keepImages = vs.keepImages)
    }

    /** Remove the open paragraph as one edit, including fonts whose glyphs cannot be rewritten. */
    fun deleteParagraph() {
        if (open == null || busy) return
        value = TextFieldValue("")
        commit()
    }

    /** Done: writes what was typed into the PDF and closes the paragraph. Unchanged text only closes it. */
    fun commit(then: () -> Unit = {}) {
        val o = open ?: return then()
        if (busy) {
            // A write is under way: [then] follows it instead of being dropped.
            val earlier = afterWrite
            afterWrite = { earlier?.invoke(); then() }
            return
        }
        val text = value.text
        if (text == o.block.text) {
            cancel()
            return then()
        }
        val document = editor.state.document
        busy = true
        scope.launch {
            try {
                val substituted = handOffPdfWrite(
                    dispatcher = engine,
                    write = { write(o, text) },
                    accept = { written ->
                        if (editor.state.document !== document || document.pdfFile != o.pdfFile ||
                            PdfFileStamp.of(o.pdfFile) != written.stamp || editor.readOnly
                        ) throw PdfKitException(string(R.string.pdf_inline_changed))
                        editor.history.push(written.step)
                        written.substituted
                    },
                    abandon = { written -> restore(o.pdfFile, written) },
                )
                close(o)
                editor.pdfReplaced()
                if (substituted != null) editor.message = string(R.string.pdf_inline_substituted, substituted)
                prefetch(editor.pageIndex)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                editor.message = failure.message ?: string(R.string.pdf_inline_failed)
            } finally {
                busy = false
            }
            then()
            afterWrite?.let { queued ->
                afterWrite = null
                queued()
            }
        }
    }

    /** What asked to follow the write under way. Main thread. */
    private var afterWrite: (() -> Unit)? = null

    private data class InlineWrite(
        val step: Command,
        val substituted: String?,
        val stamp: PdfFileStamp,
        val before: Long,
        val rewrite: PdfRewriteStep?,
    )

    /** Writes [text] as [o] on the engine thread. The revision stays provisional until history accepts it. */
    private fun write(o: PdfInlineOpen, text: String): InlineWrite {
        val file = o.pdfFile
        if (PdfFileStamp.of(file) != o.stamp) throw PdfKitException(string(R.string.pdf_inline_changed))
        // Commit consumes the native paragraph before saving its bytes. A failed save leaves
        // the UI open; rebuild that paragraph from the unchanged file before another attempt.
        if (kit == null || kitFile != file || kitStamp != o.stamp || !paragraphOpen) reopenForWrite(o)
        val kit = checkNotNull(kit)
        val substituted = kit.inlineCommit(text)
        paragraphOpen = false
        // From here the engine holds the edit, so it reads afresh next time whatever happens.
        kitStamp = null
        val bytes = kit.saveRebased()
        // Under the lock an undo also holds, so the file cannot change between the check and the write.
        return synchronized(PdfFileWrites.lock) {
            if (PdfFileStamp.of(file) != o.stamp) throw PdfKitException(string(R.string.pdf_inline_changed))
            val before = file.length()
            val incremental = bytes.size > before && PdfFileWrites.startsTheSame(file, bytes)
            // A damaged PDF is written whole: keep both versions on disk instead.
            val rewrite = if (incremental) null else PdfFileWrites.rewriteStep(editor, file, bytes, this::swap)
            val step = rewrite ?: PdfInlineEditCommand(before, bytes.copyOfRange(before.toInt(), bytes.size), Revisions(file))
            if (!PdfFileWrites.replace(file, bytes)) {
                rewrite?.discard()
                throw PdfKitException(string(R.string.pdf_inline_failed))
            }
            val stamp = PdfFileStamp.of(file)
            kitStamp = stamp
            InlineWrite(step, substituted, stamp, before, rewrite)
        }
    }

    /** Recreate a consumed engine paragraph without changing the preview still shown to the user. */
    private fun reopenForWrite(o: PdfInlineOpen) {
        releaseEngine()
        if (ensureKit(o.pdfFile) != o.stamp) throw PdfKitException(string(R.string.pdf_inline_changed))
        val preview = File.createTempFile("inline-retry-", ".pdf", editor.appContext.cacheDir)
        try {
            val font = File.createTempFile("inline-retry-", ".font", editor.appContext.cacheDir)
            try {
                checkNotNull(kit).inlineOpen(checkNotNull(o.page.pdfPage), o.block.index, o.block.grouped, preview, font)
                paragraphOpen = true
            } finally {
                font.delete()
            }
        } catch (failure: Exception) {
            releaseEngine()
            throw failure
        } finally {
            preview.delete()
        }
    }

    /** Roll back a write that did not reach history, unless a later change already replaced it. */
    private suspend fun restore(file: File, written: InlineWrite) {
        val restored = withContext(Dispatchers.IO) {
            synchronized(PdfFileWrites.lock) {
                if (PdfFileStamp.of(file) != written.stamp) return@synchronized false
                val length = file.length()
                val restored = written.rewrite?.restoreBefore(length) ?: PdfFileWrites.cut(file, written.before, length)
                if (restored) written.rewrite?.discard()
                restored
            }
        }
        if (!restored) throw PdfKitException(string(R.string.pdf_inline_restore_failed))
    }

    /** Cancel: closes the paragraph without an edit. */
    fun cancel() {
        val o = open ?: return
        scope.launch(engine) {
            runCatching { kit?.inlineClose() }
            paragraphOpen = false
        }
        close(o)
    }

    private fun close(o: PdfInlineOpen) {
        if (open === o) {
            open = null
            draft = null
        }
        if (o.closed) return
        o.closed = true
        scope.launch(engine) {
            runCatching { o.preview.close() }
            o.previewFile.delete()
            o.fontFile.delete()
        }
    }

    /** The Text tool was put down: the open paragraph is committed, and the engine and what it read let go. */
    fun leave() {
        // A commit that failed keeps the paragraph open with its text, rather than losing it.
        if (open != null) commit { if (open == null) release() } else release()
    }

    /** Lets go of the engine and what it read; a paragraph left open is closed without an edit. */
    fun release() {
        if (open != null) cancel()
        listings.clear()
        unreadable.clear()
        waiting = null
        scope.launch(engine) { releaseEngine() }
    }

    /** The editor is going: nothing more runs. */
    fun dispose() {
        open?.let { o ->
            o.closed = true
            thread.execute {
                runCatching { o.preview.close() }
                o.previewFile.delete()
                o.fontFile.delete()
            }
        }
        open = null
        listings.clear()
        thread.execute { releaseEngine() }
        thread.shutdown()
        scope.cancel()
    }

    // --- the PDF on disk ---

    /** Swaps the PDF by [op] (true when it changed it) on the shared write thread, then reads it again. */
    private fun swap(file: File, op: () -> Boolean) {
        // An undo or redo while a paragraph is open ends it: its text is from before.
        if (open != null) cancel()
        PdfFileWrites.step(editor, file, { prefetch(editor.pageIndex) }, op)
    }

    /** An appended revision cut off or put back. */
    private inner class Revisions(private val file: File) : PdfRevisionFile {
        override fun cut(length: Long, expected: Long) = swap(file) { PdfFileWrites.cut(file, length, expected) }

        override fun append(revision: ByteArray, expected: Long) = swap(file) { PdfFileWrites.append(file, revision, expected) }
    }

    companion object {
        /** How far beside a paragraph a tap still opens it, in dp. */
        const val TAP_SLOP_DP = 6.0
    }
}

/** PDF tools ▸ Edit text: arms the Text tool, whose tap on the page's text edits it in place. */
internal fun Editor.startPdfInlineEditing() {
    selectTool(Tool.TEXT)
    message = appContext.getString(R.string.pdf_inline_hint)
}
