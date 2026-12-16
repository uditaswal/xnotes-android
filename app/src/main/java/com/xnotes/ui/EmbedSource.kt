package com.xnotes.ui

import android.graphics.Bitmap
import android.net.Uri
import com.xnotes.R
import com.xnotes.core.md.Embeds
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.EmbedContent
import com.xnotes.core.text.EmbedNotice
import com.xnotes.core.text.EmbedResolver
import com.xnotes.core.text.FlowImage
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.MarkdownParser
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.WikiNote
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.PdfSource
import com.xnotes.platform.readFlowImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Finds and reads what `![[...]]` embeds point at for one editor, and hands the flow engine the answers
 * from a cache so layout never waits. A target not read yet shows "Loading" and republishes the flow
 * when it lands. [refresh] reads everything shown again, which is how an embed picks up a change made
 * to its source: on opening the note and whenever the window comes back into focus.
 */
internal class EmbedHost(private val editor: Editor) : EmbedResolver {
    private val cache = HashMap<String, EmbedContent>()
    private val sources = HashMap<String, String>()
    private val loading = HashSet<String>()
    private var shownCaretPara = -1
    private var owner: String? = null
    private var generation = 0L

    private fun checkOwner() {
        if (owner == editor.shownUri) return
        owner = editor.shownUri
        // The pictures read for the note that was shown are no longer drawn; their files go with them.
        val spent = workDir()
        editor.autosaveScope.launch(Dispatchers.IO) { spent.deleteRecursively() }
        generation++
        cache.clear()
        sources.clear()
        loading.clear()
    }

    /** Opens a note beside this one; installed by the screen around the editor. */
    var openBeside: ((String) -> Unit)? = null

    fun install(layout: FlowLayout) {
        val embeds = layout.embeds
        embeds.resolver = this
        embeds.enabled = { editor.openIsMarkdown }
        embeds.trail = { listOf(hostKey()) }
        embeds.revealed = { para -> caretPara() >= 0 && editor.flowText.surface.flow.paragraphs.getOrNull(caretPara()) === para }
        val words = EmbedNotice.entries.associateWith {
            editor.appContext.getString(
                when (it) {
                    EmbedNotice.LOADING -> R.string.embed_loading
                    EmbedNotice.MISSING -> R.string.embed_missing
                    EmbedNotice.CYCLE -> R.string.embed_cycle
                    EmbedNotice.DEPTH -> R.string.embed_depth
                    EmbedNotice.UNSUPPORTED -> R.string.embed_unsupported
                    EmbedNotice.MORE -> R.string.embed_more
                },
            )
        }
        embeds.noticeText = { words.getValue(it) }
    }

    // --- the caret's embed ---

    /** The paragraph holding the caret when it is an embed's source, else -1. */
    fun caretPara(): Int {
        if (!editor.flowText.active || !editor.openIsMarkdown) return -1
        val at = editor.flowText.selection.end.para
        val text = editor.flowText.surface.flow.paragraphs.getOrNull(at)?.plainText() ?: return -1
        return if (Embeds.parse(text) != null) at else -1
    }

    /** True when the caret has moved into or out of an embed since the frame on screen was laid out. */
    fun stale(): Boolean = caretPara() != shownCaretPara

    /** Records what the frame just laid out shows. */
    fun published() {
        shownCaretPara = caretPara()
    }

    /** The embed the caret is in, or null. */
    fun caretRef(): Embeds.Ref? {
        val at = caretPara().takeIf { it >= 0 } ?: return null
        return Embeds.parse(editor.flowText.surface.flow.paragraphs[at].plainText())
    }

    // --- reading ---

    override fun resolve(ref: Embeds.Ref, trail: List<String>): EmbedContent {
        checkOwner()
        cache[ref.key]?.let { return it }
        if (loading.add(ref.key)) read(ref)
        return EmbedContent.Loading
    }

    /** Reads every embed shown again; ones that came out the same keep what they had. */
    fun refresh() {
        checkOwner()
        if (cache.isEmpty()) return
        val shown = editor.flowText.surface.flow.paragraphs.mapNotNull { Embeds.parse(it.plainText()) }.associateBy { it.key }
        val removed = cache.keys.retainAll(shown.keys)
        sources.keys.retainAll(shown.keys)
        // Pictures and PDF pages are not read again: each read writes a new file, and they rarely change.
        for ((key, ref) in shown) if (ref.kind == Embeds.Kind.NOTE && key in cache && loading.add(key)) read(ref)
        if (removed && editor.openIsMarkdown) editor.republishFlow(invalidate = true)
    }

    private fun read(ref: Embeds.Ref) {
        val request = generation
        editor.autosaveScope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { load(ref) }.getOrNull() }
            checkOwner()
            if (generation != request) return@launch
            loading.remove(ref.key)
            val (content, text) = found ?: (EmbedContent.Missing to null)
            val old = cache[ref.key]
            val same = old is EmbedContent.Body && content is EmbedContent.Body && text != null && sources[ref.key] == text
            if (!same) {
                cache[ref.key] = content
                if (text != null) sources[ref.key] = text else sources.remove(ref.key)
                editor.republishFlow(invalidate = true)
                editor.onRender()
            }
        }
    }

    /** The content of [ref] and the text it was made from, read off the main thread. */
    private suspend fun load(ref: Embeds.Ref): Pair<EmbedContent, String?> {
        val note = noteFor(ref) ?: return EmbedContent.Missing to null
        val uri = note.destination
        return when (ref.kind) {
            Embeds.Kind.NOTE -> {
                val source = editor.markdownNotes.read(uri) ?: return EmbedContent.Unsupported to null
                val section = Embeds.section(source.body, ref) ?: return EmbedContent.Missing to null
                val paragraphs = MarkdownParser.parse(section, portable = true)
                editor.markdownNotes.loadFlowImages(uri, paragraphs)
                EmbedContent.Body(paragraphs) to section
            }
            Embeds.Kind.IMAGE -> imageBody(uri)?.let { it to null } ?: (EmbedContent.Unsupported to null)
            Embeds.Kind.PDF -> pdfBody(uri, ref.page ?: 1)?.let { it to null } ?: (EmbedContent.Unsupported to null)
        }
    }

    // One folder per host and note shown, so leaving a note can delete what was read for it.
    private val folder = "embeds/${System.identityHashCode(this)}"

    private fun workDir(): File = File(editor.appContext.cacheDir, "$folder/$generation").also { it.mkdirs() }

    private fun imageBody(uri: String): EmbedContent.Body? {
        val resolver = editor.appContext.contentResolver
        val image = readFlowImage(workDir(), AndroidImageCodec(), editor.markdownNotes::copyLimited) { resolver.openInputStream(Uri.parse(uri)) } ?: return null
        return pictureBody(image)
    }

    private fun pictureBody(image: FlowImage): EmbedContent.Body =
        EmbedContent.Body(listOf(Paragraph(mutableListOf(Run(FlowImage.CHARACTER.toString(), CharStyle(image = image))))))

    /** Page [page] (1-based) of the PDF at [uri], drawn as a picture. */
    private fun pdfBody(uri: String, page: Int): EmbedContent.Body? {
        val resolver = editor.appContext.contentResolver
        val temp = File.createTempFile("embed", ".pdf", workDir())
        val png = File.createTempFile("embed", ".png", workDir())
        try {
            resolver.openInputStream(Uri.parse(uri))?.use { input -> temp.outputStream().use { editor.markdownNotes.copyLimited(input, it) } } ?: return null
            val source = PdfSource.create(temp) ?: return null
            try {
                if (page !in 1..source.pageCount) return null
                val index = page - 1
                val (w, h) = source.pageSizePoints(index) ?: return null
                if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f) return null
                val scale = minOf(PAGE_PX / w.toDouble(), MAX_HEIGHT / h.toDouble())
                val width = (scale * w).toInt().coerceIn(1, PAGE_PX)
                val height = (scale * h).toInt().coerceIn(1, MAX_HEIGHT)
                val surface = source.renderPage(index, width, height) ?: return null
                try {
                    png.outputStream().use { check(surface.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally {
                    surface.recycle()
                }
            } finally {
                source.close()
            }
            val image = readFlowImage(workDir(), AndroidImageCodec()) { png.inputStream() } ?: return null
            return pictureBody(image)
        } finally {
            temp.delete()
            png.delete()
        }
    }

    // --- finding ---

    suspend fun noteFor(ref: Embeds.Ref): WikiNote? {
        val origin = editor.shownUri ?: return null
        val target = ref.target
        val file = if (ref.kind == Embeds.Kind.NOTE && !target.endsWith(".md", true) &&
            !target.endsWith(".markdown", true)) "$target.md" else target
        // Images are absent from the explorer's document list. Resolve real sibling names and
        // attachment paths through SAF, whose document IDs need not contain the filename.
        return withContext(Dispatchers.IO) {
            val uri = editor.markdownNotes.relativeUri(origin, file, ignoreCase = true)?.toString()
                ?: editor.markdownNotes.relativeUri(origin, Uri.encode(file, "/"), ignoreCase = true)?.toString()
                ?: libraryNote(origin, ref)
                ?: return@withContext null
            WikiNote(ref.name, uri)
        }
    }

    /**
     * A note named anywhere in the library, the way wikilinks and Obsidian find it (the shortest path wins),
     * for an embed whose note is not beside this one. IO.
     */
    private fun libraryNote(origin: String, ref: Embeds.Ref): String? {
        if (ref.kind != Embeds.Kind.NOTE) return null
        val tree = editor.markdownNotes.treeOf(Uri.parse(origin)) ?: return null
        return runCatching { editor.markdownNotes.index(tree) { true }.resolve(origin, ref.target)?.uri }.getOrNull()
    }

    /**
     * The open note as an embed names it: its file name without `.md`, which is what a link writes, not
     * the title its frontmatter may give it. Keys the cycle check.
     */
    private fun hostKey(): String =
        com.xnotes.core.util.DocumentKind.stripSuffix(editor.state.document.displayName ?: editor.shownTitle)
            .lowercase(java.util.Locale.ROOT)

    /** The headings of the note called [name], for a picker; empty when it cannot be read. */
    suspend fun headingsOf(name: String): List<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val ref = Embeds.Ref(name.trim())
        if (ref.kind != Embeds.Kind.NOTE) return@withContext emptyList()
        val note = noteFor(ref) ?: return@withContext emptyList()
        val source = editor.markdownNotes.read(note.destination) ?: return@withContext emptyList()
        Embeds.headingList(source.body)
    }

    /** The text of the note [ref] names, for an export that writes embeds out. Blocks; not on the main thread. */
    fun bodyBlocking(ref: Embeds.Ref): String? = kotlinx.coroutines.runBlocking {
        val note = noteFor(ref) ?: return@runBlocking null
        withContext(Dispatchers.IO) { editor.markdownNotes.read(note.destination)?.body }
    }

    /** [markdown] with its embeds written out as their text, for Word and other exports. */
    fun expandForExport(markdown: String): String =
        Embeds.expand(markdown, listOf(hostKey()), ::bodyBlocking)

    /**
     * Replaces each embed paragraph of [flow], a private copy made for an export, with the text it
     * shows, set as a quote. Blocks, so not on the main thread.
     */
    fun expandFlow(flow: com.xnotes.core.text.TextFlow) {
        val host = listOf(hostKey())
        var i = flow.paragraphs.size - 1
        while (i >= 0) {
            val ref = Embeds.parse(flow.paragraphs[i].plainText())
            if (ref != null && ref.kind == Embeds.Kind.NOTE && Embeds.cut(host, ref.noteKey) == null) {
                val note = kotlinx.coroutines.runBlocking { noteFor(ref) }
                val source = note?.let { editor.markdownNotes.read(it.destination) }
                val section = source?.let { Embeds.section(it.body, ref) }
                if (note != null && section != null) {
                    val text = Embeds.expand(section, host + ref.noteKey, ::bodyBlocking)
                    val paragraphs = MarkdownParser.parse(text, portable = true)
                    editor.markdownNotes.loadFlowImages(note.destination, paragraphs)
                    val quote = com.xnotes.core.text.FlowQuote()
                    for (p in paragraphs) if (p.table == null && p.codeLang == null && !p.rule) p.quote = quote
                    flow.paragraphs.removeAt(i)
                    flow.paragraphs.addAll(i, paragraphs)
                }
            }
            i--
        }
    }

    private companion object {
        const val PAGE_PX = 1000
        const val MAX_HEIGHT = 2400
    }
}
