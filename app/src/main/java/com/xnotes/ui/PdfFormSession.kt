package com.xnotes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.xnotes.R
import com.xnotes.canvas.PdfInlineEditCommand
import com.xnotes.canvas.PdfInlineEditGeometry
import com.xnotes.canvas.PdfRevisionFile
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.Command
import com.xnotes.core.model.Page
import com.xnotes.core.model.displayPoint
import com.xnotes.core.model.sourcePoint
import com.xnotes.core.pdf.PdfPageGeometry
import com.xnotes.core.pdfform.FormFieldInfo
import com.xnotes.core.pdfform.FormFieldKind
import com.xnotes.core.pdfform.FormNavigation
import com.xnotes.core.pdfform.FormProfile
import com.xnotes.core.pdfform.FormStop
import com.xnotes.platform.PdfFormBlank
import com.xnotes.platform.PdfFormValue
import com.xnotes.platform.PdfForms
import com.xnotes.platform.PdfFormsProfile
import com.xnotes.platform.PdfKitException
import com.xnotes.platform.PdfSource
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The field open for filling, where it sits, and the PDF it was read from. */
internal class PdfFormOpen(val stop: FormStop, val page: Page, val pdfGeometry: PdfPageGeometry, val stamp: PdfFileStamp) {
    val field: FormFieldInfo get() = stop.field
}

/**
 * Filling a PDF's form in place, for one editor. A tap on a field of a PDF page ([tap]) opens it:
 * a text or date field gets a text field laid exactly over its box, with the previous and next
 * field and one-tap suggestions above the keyboard; a choice field lists its options there; a
 * check box or radio button turns at once. Each value is written by the Rust engine ([PdfForms])
 * with fresh appearance streams, saved as one incremental revision and one undo step, the way the
 * in-place text editor ([PdfInlineEditSession]) saves its edits.
 *
 * The engine runs on one thread of its own, in order, and stays open while a PDF note is open;
 * the fields are read again only when the PDF on disk changes.
 */
internal class PdfFormSession(private val editor: Editor) {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "pdf-forms").apply { isDaemon = true } }
    private val engine = thread.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // The engine thread's own.
    private var forms: PdfForms? = null
    private var formsFile: File? = null
    private var formsStamp: PdfFileStamp? = null
    private var source: PdfSource? = null

    /** The form as read from [file] at [stamp]. Main thread. */
    private class Listing(val file: File, val stamp: PdfFileStamp, val fields: List<FormFieldInfo>)

    private var listing: Listing? = null
    private var loading = false

    /** Each note page's display map, by its PDF key. Main thread. */
    private val geometries = HashMap<Int, PdfPageGeometry>()

    /** The fields of the PDF as last read: empty for a PDF with no form. */
    var fields by mutableStateOf<List<FormFieldInfo>>(emptyList())
        private set

    var open by mutableStateOf<PdfFormOpen?>(null)
        private set

    /** What is typed in the open text field. */
    var value by mutableStateOf(TextFieldValue(""))

    var busy by mutableStateOf(false)
        private set

    /** The saved details offered as one-tap values. */
    var profile by mutableStateOf(FormProfile())
        private set

    private fun enabled(): Boolean = PdfForms.available && !editor.readOnly

    private fun string(id: Int, vararg args: Any): String = editor.appContext.getString(id, *args)

    // --- reading the form ---

    /** Reads the form of the note's PDF, unless it is already read as the file now stands. */
    fun prefetch() {
        if (!enabled()) return
        val file = editor.state.document.pdfFile ?: return clear()
        val stamp = PdfFileStamp.of(file)
        val known = listing
        if (known != null && known.file == file && known.stamp == stamp) return readGeometries(file)
        if (loading) return
        loading = true
        scope.launch {
            val read = withContext(engine) {
                runCatching { Listing(file, ensureForms(file), checkNotNull(forms).fields()) }.getOrNull()
            }
            loading = false
            if (editor.state.document.pdfFile != file) return@launch
            if (read == null) {
                listing = Listing(file, stamp, emptyList())
                fields = emptyList()
                return@launch
            }
            listing = read
            fields = read.fields
            geometries.clear()
            readGeometries(file)
            // A field open from before the PDF changed under it is let go.
            open?.let { o -> if (o.stamp != read.stamp) close() }
        }
    }

    /** Reads the display map of each note page that shows a field and has none yet. */
    private fun readGeometries(file: File) {
        val doc = editor.state.document
        val formPages = fields.flatMap { f -> f.widgets.map { it.page } }.toSet()
        val wanted = doc.pages.mapNotNull { p ->
            val key = p.pdfKey ?: return@mapNotNull null
            val pdfPage = p.pdfPage ?: return@mapNotNull null
            if (pdfPage in formPages && key !in geometries) key else null
        }.distinct()
        if (wanted.isEmpty()) return
        scope.launch {
            val read = withContext(engine) {
                runCatching {
                    ensureForms(file)
                    wanted.mapNotNull { key -> source?.pageGeometry(key)?.let { key to it } }
                }.getOrDefault(emptyList())
            }
            if (editor.state.document.pdfFile == file) read.forEach { (k, g) -> geometries[k] = g }
        }
    }

    /** Opens the engine on [file] as it now stands, unless it already is. Engine thread. */
    private fun ensureForms(file: File): PdfFileStamp {
        val stamp = PdfFileStamp.of(file)
        if (forms != null && formsFile == file && formsStamp == stamp) return stamp
        releaseEngine()
        forms = PdfForms.open(file.readBytes())
        source = PdfSource.open(file)
        formsFile = file
        formsStamp = stamp
        return stamp
    }

    private fun releaseEngine() {
        runCatching { forms?.close() }
        runCatching { source?.close() }
        forms = null
        source = null
        formsFile = null
        formsStamp = null
    }

    private fun clear() {
        if (open != null) close()
        listing = null
        fields = emptyList()
        geometries.clear()
    }

    fun loadProfile() {
        profile = PdfFormsProfile.load(editor.appContext)
    }

    fun saveProfile(p: FormProfile) {
        profile = p
        PdfFormsProfile.save(editor.appContext, p)
    }

    // --- a tap ---

    /**
     * A tap at [local] (page pixels) on note page [pageIndex]. True when it landed on a field of
     * the PDF's form, which then opens (or, for a check box or radio button, turns); false leaves
     * the tap to whatever else the page does with it.
     */
    fun tap(pageIndex: Int, local: Pt): Boolean {
        if (!enabled() || fields.isEmpty()) return false
        val doc = editor.state.document
        val file = doc.pdfFile ?: return false
        val known = listing ?: return false
        if (known.file != file || known.stamp != PdfFileStamp.of(file)) return false
        val page = doc.pages.getOrNull(pageIndex) ?: return false
        val pdfPage = page.pdfPage ?: return false
        val key = page.pdfKey ?: return false
        val pdf = geometries[key] ?: return false
        val user = geometry(page, pdf).userOfPage(local) ?: return false
        val state = editor.state
        val slop = TAP_SLOP_DP * state.devicePxPerDp / state.zoom.coerceAtLeast(0.01) / pxPerPt()
        val stop = FormNavigation.hit(fields, pdfPage, user, slop) ?: return false
        // A field being written takes the tap, so nothing else happens under it meanwhile.
        if (busy) return true
        val next = { begin(stop, page, pdf, known.stamp) }
        if (open != null) commit(next) else next()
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

    // --- opening, stepping, writing ---

    private fun begin(stop: FormStop, page: Page, pdf: PdfPageGeometry, stamp: PdfFileStamp) {
        val f = stop.field
        when (f.kind) {
            FormFieldKind.CHECKBOX -> write(f.name, if (FormNavigation.turnsOff(f, stop.widget)) PdfFormValue.Check(false) else PdfFormValue.Widget(stop.widget.index))
            FormFieldKind.RADIO -> write(f.name, PdfFormValue.Widget(stop.widget.index))
            else -> {
                if (profile.isEmpty) loadProfile()
                value = TextFieldValue(f.text, TextRange(f.text.length))
                open = PdfFormOpen(stop, page, pdf, stamp)
            }
        }
    }

    /** Opens the field before or after the open one in the PDF's tab order, writing the open one first. */
    fun step(forward: Boolean) {
        val o = open ?: return
        val target = FormNavigation.step(FormNavigation.keyboardStops(fields), o.field.name, forward) ?: return commit()
        commit { openStop(target) }
    }

    /** Whether there is a field before (or after) the open one. */
    fun canStep(forward: Boolean): Boolean {
        val o = open ?: return false
        return FormNavigation.step(FormNavigation.keyboardStops(fields), o.field.name, forward) != null
    }

    /** Opens [stop], on whichever note page shows its widget. */
    private fun openStop(stop: FormStop) {
        val doc = editor.state.document
        val file = doc.pdfFile ?: return
        val known = listing ?: return
        // Fields read afresh after the write: open the field as it now is.
        val field = fields.firstOrNull { it.name == stop.field.name } ?: stop.field
        val widget = field.widgets.firstOrNull { it.index == stop.widget.index } ?: stop.widget
        val page = doc.pages.firstOrNull { it.pdfPage == widget.page } ?: return
        val key = page.pdfKey ?: return
        if (known.file != file) return
        val go = { pdf: PdfPageGeometry ->
            reveal(page, pdf, widget.rect)
            begin(FormStop(field, widget), page, pdf, known.stamp)
        }
        geometries[key]?.let { return go(it) }
        // The page's display map is not read yet (a form just made): read it, then open.
        scope.launch {
            val pdf = withContext(engine) { runCatching { ensureForms(file); source?.pageGeometry(key) }.getOrNull() } ?: return@launch
            if (editor.state.document.pdfFile != file) return@launch
            geometries[key] = pdf
            go(pdf)
        }
    }

    /** Scrolls the view so [rect] (user space) of [page] sits in the top part of the screen. */
    private fun reveal(page: Page, pdf: PdfPageGeometry, rect: DoubleArray) {
        val state = editor.state
        val pi = state.document.pages.indexOfFirst { it === page }
        if (pi < 0) return
        val r = geometry(page, pdf).rectToView(rect)
        val target = state.viewportH * REVEAL_AT
        if (r.top < 0 || r.bottom > state.viewportH * 0.55) {
            state.scrollBy(0.0, r.top - target)
            editor.view.requestRender()
        }
    }

    /** A choice was picked in the open combo or list box. */
    fun choose(exports: List<String>) {
        val o = open ?: return
        write(o.field.name, PdfFormValue.Choice(exports)) { close() }
    }

    /** Puts [text] (a suggestion) in the open field as if typed. */
    fun suggest(text: String) {
        value = TextFieldValue(text, TextRange(text.length))
    }

    /** Done: writes what was typed and closes the field. Unchanged text only closes it. */
    fun commit(then: () -> Unit = {}) {
        val o = open ?: return then()
        if (busy) return
        val f = o.field
        if (!f.kind.typed && !(f.kind == FormFieldKind.COMBO && f.editable)) {
            close()
            return then()
        }
        val text = value.text
        if (text == f.text) {
            close()
            return then()
        }
        write(f.name, PdfFormValue.Text(text)) {
            close()
            then()
        }
    }

    /** Cancel: closes the field without writing. */
    fun cancel() {
        if (open != null) close()
    }

    private fun close() {
        open = null
    }

    /** Writes [v] into field [name] and the PDF to disk, as one undo step. [then] runs on success. */
    private fun write(name: String, v: PdfFormValue, then: () -> Unit = {}) {
        val file = editor.state.document.pdfFile ?: return
        val known = listing ?: return
        busy = true
        scope.launch {
            val result = withContext(engine) {
                runCatching {
                    if (ensureForms(file) != known.stamp) throw PdfKitException(string(R.string.pdf_forms_changed))
                    val forms = checkNotNull(forms)
                    val after = forms.setValue(name, v)
                    after to save(file, known.stamp)
                }
            }
            busy = false
            result.onSuccess { (after, step) -> landed(file, after, step); then() }
                .onFailure { editor.message = it.message ?: string(R.string.pdf_forms_failed) }
        }
    }

    /** A write is on disk: keep the new listing, take the undo step and have the editor read the PDF again. */
    private fun landed(file: File, after: List<FormFieldInfo>, step: Command) {
        if (editor.state.document.pdfFile != file) return
        listing = Listing(file, PdfFileStamp.of(file), after)
        fields = after
        editor.history.push(step)
        editor.pdfReplaced()
    }

    /** Saves the engine's document over [file]; returns the undo step. Engine thread. */
    private fun save(file: File, stamp: PdfFileStamp): Command {
        if (PdfFileStamp.of(file) != stamp) throw PdfKitException(string(R.string.pdf_forms_changed))
        val forms = checkNotNull(forms)
        // From here the engine holds the change, so it reads afresh next time whatever happens.
        formsStamp = null
        val bytes = forms.saveRebased()
        val before = file.length()
        val step: Command = if (bytes.size > before && startsTheSame(file, bytes)) {
            PdfInlineEditCommand(before, bytes.copyOfRange(before.toInt(), bytes.size), Revisions(file))
        } else {
            // Flattened or damaged: the PDF is written whole, and the step keeps both versions.
            val cache = editor.appContext.cacheDir
            val was = File.createTempFile("form-before-", ".pdf", cache).also { file.copyTo(it, overwrite = true) }
            val now = File.createTempFile("form-after-", ".pdf", cache).also { it.writeBytes(bytes) }
            Rewrite(file, was, now)
        }
        if (!replace(file, bytes)) throw PdfKitException(string(R.string.pdf_forms_failed))
        formsStamp = PdfFileStamp.of(file)
        return step
    }

    // --- the whole form: PDF tools ▸ Forms ---

    /** Runs [change] on the engine and saves the PDF as one undo step; [done] gets its answer and the fields after it. */
    fun <T> wholeForm(change: (PdfForms) -> T, done: (T) -> Unit) {
        if (!enabled()) return
        val file = editor.state.document.pdfFile ?: return
        if (open != null) close()
        busy = true
        scope.launch {
            val result = withContext(engine) {
                runCatching {
                    val stamp = ensureForms(file)
                    val forms = checkNotNull(forms)
                    val answer = change(forms)
                    val step = save(file, stamp)
                    Triple(answer, forms.fields(), step)
                }
            }
            busy = false
            result.onSuccess { (answer, after, step) ->
                landed(file, after, step)
                geometries.clear()
                readGeometries(file)
                done(answer)
            }.onFailure { editor.message = it.message ?: string(R.string.pdf_forms_failed) }
        }
    }

    /** The blanks of printed PDF page [pdfPage]; [done] gets them, empty when there are none or it failed. */
    fun detect(pdfPage: Int, done: (List<PdfFormBlank>) -> Unit) {
        val file = editor.state.document.pdfFile ?: return done(emptyList())
        busy = true
        scope.launch {
            val found = withContext(engine) { runCatching { ensureForms(file); checkNotNull(forms).detect(pdfPage) }.getOrDefault(emptyList()) }
            busy = false
            done(found)
        }
    }

    /** Opens the first field of the form in tab order, or the first one on note page [pageIndex]. */
    fun startFilling(pageIndex: Int? = null) {
        val stops = FormNavigation.keyboardStops(fields)
        val pdfPage = pageIndex?.let { editor.state.document.pages.getOrNull(it)?.pdfPage }
        val first = stops.firstOrNull { it.widget.page == pdfPage } ?: stops.firstOrNull() ?: return
        openStop(first)
    }

    /** Lets go of the engine and what it read; a field left open is closed without writing. */
    fun release() {
        close()
        listing = null
        fields = emptyList()
        geometries.clear()
        scope.launch(engine) { releaseEngine() }
    }

    /** The editor is going: nothing more runs. */
    fun dispose() {
        open = null
        thread.execute { releaseEngine() }
        thread.shutdown()
        scope.cancel()
    }

    // --- the PDF on disk ---

    private fun startsTheSame(file: File, bytes: ByteArray): Boolean = RandomAccessFile(file, "r").use { f ->
        val length = f.length()
        val window = minOf(length, CHECK_WINDOW.toLong()).toInt()
        val buf = ByteArray(window)
        f.seek(0)
        f.readFully(buf)
        if (!(0 until window).all { buf[it] == bytes[it] }) return@use false
        val from = length - window
        f.seek(from)
        f.readFully(buf)
        (0 until window).all { buf[it] == bytes[(from + it).toInt()] }
    }

    private fun replace(file: File, bytes: ByteArray): Boolean {
        val staged = File(file.parentFile, file.name + ".edit")
        return runCatching { staged.writeBytes(bytes) }.isSuccess && (staged.renameTo(file) || run { staged.delete(); false })
    }

    /** Swaps the PDF for what [next] makes of it (null: leave it), then has the editor read it again. */
    private fun swap(file: File, next: () -> ByteArray?) {
        if (open != null) close()
        scope.launch {
            val done = withContext(engine) { runCatching { next()?.let { replace(file, it) } ?: false }.getOrDefault(false) }
            if (done && editor.state.document.pdfFile == file) editor.pdfReplaced()
            prefetch()
        }
    }

    private inner class Revisions(private val file: File) : PdfRevisionFile {
        override fun cut(length: Long, expected: Long) = swap(file) {
            if (file.length() != expected) null else RandomAccessFile(file, "r").use { f -> ByteArray(length.toInt()).also { f.readFully(it) } }
        }

        override fun append(revision: ByteArray, expected: Long) = swap(file) {
            if (file.length() != expected) null else file.readBytes() + revision
        }
    }

    private inner class Rewrite(private val file: File, private val was: File, private val now: File) : Command {
        private var applied = true

        override fun undo() {
            if (!applied) return
            applied = false
            swap(file) { if (file.length() == now.length()) was.readBytes() else null }
        }

        override fun redo() {
            if (applied) return
            applied = true
            swap(file) { if (file.length() == was.length()) now.readBytes() else null }
        }
    }

    companion object {
        /** How far beside a field a tap still opens it, in dp. */
        const val TAP_SLOP_DP = 4.0

        /** How much of the start and the end of the PDF is compared before a write is stored as an appended revision. */
        const val CHECK_WINDOW = 64 * 1024

        /** Where on screen a field stepped to is brought, as a share of the view's height. */
        const val REVEAL_AT = 0.25
    }
}
