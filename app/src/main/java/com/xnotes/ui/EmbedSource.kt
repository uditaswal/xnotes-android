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

    /** Opens a note beside this one; installed by the screen around the editor. */
    var openBeside: ((String) -> Unit)? = null

    fun install(layout: FlowLayout) {
        val embeds = layout.embeds
        embeds.resolver = this
        embeds.enabled = { editor.openIsMarkdown }
        embeds.trail = { listOf(editor.shownTitle.lowercase(java.util.Locale.ROOT)) }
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
        cache[ref.key]?.let { return it }
        if (loading.add(ref.key)) read(ref)
        return EmbedContent.Loading
    }

    /** Reads every embed shown again; ones that came out the same keep what they had. */
    fun refresh() {
        val keys = cache.keys.toList()
        for (key in keys) {
            val ref = editor.flowText.surface.flow.paragraphs.firstNotNullOfOrNull { Embeds.parse(it.plainText())?.takeIf { r -> r.key == key } }
                ?: run { cache.remove(key); sources.remove(key); null }
            if (ref != null && loading.add(key)) read(ref)
        }
    }

    private fun read(ref: Embeds.Ref) {
        editor.autosaveScope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { load(ref) }.getOrNull() }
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
                val file = Uri.decode(uri).substringAfterLast('/').lowercase()
                if (!file.endsWith(".md") && !file.endsWith(".markdown")) return EmbedContent.Unsupported to null
                val source = editor.markdownNotes.read(uri) ?: return EmbedContent.Unsupported to null
                val section = Embeds.section(source.body, ref) ?: return EmbedContent.Missing to null
                val paragraphs = MarkdownParser.parse(section, portable = true)
                editor.markdownNotes.loadFlowImages(uri, paragraphs)
                EmbedContent.Body(paragraphs) to section
            }
            Embeds.Kind.IMAGE -> imageBody(uri)?.let { it to uri } ?: (EmbedContent.Unsupported to null)
            Embeds.Kind.PDF -> pdfBody(uri, ref.page ?: 1)?.let { it to "$uri#${ref.page}" } ?: (EmbedContent.Unsupported to null)
        }
    }

    private fun workDir(): File = File(editor.appContext.cacheDir, "embeds").also { it.mkdirs() }

    private fun imageBody(uri: String): EmbedContent.Body? {
        val resolver = editor.appContext.contentResolver
        val image = readFlowImage(workDir(), AndroidImageCodec()) { resolver.openInputStream(Uri.parse(uri)) } ?: return null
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
            resolver.openInputStream(Uri.parse(uri))?.use { input -> temp.outputStream().use { input.copyTo(it) } } ?: return null
            val source = PdfSource.create(temp) ?: return null
            try {
                val index = (page - 1).coerceIn(0, source.pageCount - 1)
                val (w, h) = source.pageSizePoints(index) ?: return null
                val width = PAGE_PX
                val height = (width * h / w).toInt().coerceAtLeast(1)
                val surface = source.renderPage(index, width, height) ?: return null
                png.outputStream().use { surface.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                surface.recycle()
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
        val notes = editor.folderWikiNotes()
        if (ref.kind == Embeds.Kind.NOTE) {
            return notes.firstOrNull { it.name.equals(ref.name, true) || it.name.equals(ref.target, true) }
        }
        return notes.firstOrNull { Uri.decode(it.destination).substringAfterLast('/').substringAfterLast(':').equals(ref.target, true) }
    }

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
        Embeds.expand(markdown, listOf(editor.shownTitle.lowercase(java.util.Locale.ROOT)), ::bodyBlocking)

    /**
     * Replaces each embed paragraph of [flow], a private copy made for an export, with the text it
     * shows, set as a quote. Blocks, so not on the main thread.
     */
    fun expandFlow(flow: com.xnotes.core.text.TextFlow) {
        val host = listOf(editor.shownTitle.lowercase(java.util.Locale.ROOT))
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
    }
}
