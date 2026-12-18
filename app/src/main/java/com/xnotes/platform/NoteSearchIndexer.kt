package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract as Saf
import android.provider.DocumentsContract.Document as Columns
import android.util.Log
import com.xnotes.core.handwriting.InkLines
import com.xnotes.core.handwriting.InkPoint
import com.xnotes.core.handwriting.InkStroke
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke
import com.xnotes.core.search.ExtractedNote
import com.xnotes.core.search.NoteText
import com.xnotes.core.search.NoteTextExtractor
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.util.DocumentKind
import com.xnotes.format.DocumentCodec
import com.xnotes.format.FileWindow
import com.xnotes.format.XnotesPdf
import com.xnotes.format.ZipTail
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Indexes one library off the UI thread. Saves coalesce by document and take precedence over ink. */
internal class NoteSearchIndexer private constructor(private val context: Context) {
    private val resolver = context.contentResolver
    private val index = NoteSearchIndex(context)
    private val guard = Any()
    private val indexWrites = Any()
    @Volatile private var root: String? = null
    private var scan = false
    private val dirty = LinkedHashSet<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val worker = ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS, LinkedBlockingQueue()) { run ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            run.run()
        }, "note-search").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    private val model by lazy { HandwritingProvider.create(context) }
    val supportsHandwriting: Boolean get() = model != null
    private val measurer by lazy { AndroidTextMeasurer() }
    private val extractor by lazy {
        NoteTextExtractor(DocumentCodec(AndroidImageCodec(), measurer), ::layout)
    }
    private val _indexing = MutableStateFlow(false)
    val indexing = _indexing.asStateFlow()
    private val _updates = MutableStateFlow(0L)
    val updates = _updates.asStateFlow()

    // Keep the ink model off the critical path for title, typed text and PDF results.
    init {
        CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher()).launch {
            for (ignored in wake) {
                try {
                    val selected = root ?: continue
                    val needsScan = synchronized(guard) {
                        if (root == selected) scan.also { scan = false } else false
                    }
                    if (needsScan) {
                        try {
                            refresh(selected)
                        } finally {
                            synchronized(guard) { if (root == selected) _indexing.value = false }
                            changed()
                        }
                    }
                    if (root == selected) drainSaves(selected)
                    if (root == selected) recognizePending(selected)
                } catch (failure: Exception) {
                    Log.w(TAG, "Could not refresh the search index", failure)
                }
            }
        }
    }

    fun selectRoot(tree: String?): Unit = synchronized(guard) {
        if (root == tree) return@synchronized
        root = tree
        scan = tree != null
        dirty.clear()
        _indexing.value = scan
        changed()
        wake.trySend(Unit)
    }

    /** Called after the output stream has closed and the saved file is readable. */
    private fun enqueue(uri: String): Unit = synchronized(guard) {
        val tree = root ?: return@synchronized
        val canonical = inTree(tree, uri) ?: return@synchronized
        dirty.add(canonical)
        wake.trySend(Unit)
    }

    /** Every indexed note's address and file name under [tree], for the quick switcher. */
    // These two trust the index: opening every file in the library on each save would be thousands of
    // provider calls (and downloads on a cloud folder). Sealing purges a note's rows, and the scan and
    // saves purge deleted ones; a stale name at worst fails to open.
    fun names(tree: String): List<Pair<String, String>> =
        if (tree != root) emptyList() else index.names(tree).takeIf { tree == root }.orEmpty()

    /** Every (tag, note address) pair in the library, for the drawer's tags. */
    fun tags(tree: String): List<Pair<String, String>> =
        visible(tree, key = { it.second }) { index.tagPairs(tree) }

    /** The notes that carry [tag] or a tag nested under it, each with an excerpt. */
    fun tagNotes(tree: String, tag: String): List<TagNoteHit> =
        visible(tree, key = { it.uri }, name = { it.name }) { index.tagNotes(tree, tag) }

    fun search(tree: String, query: String): List<SearchHit> =
        visible(tree, key = { it.uri }, name = { it.name }) { index.search(tree, query) }

    // A deleted or newly sealed file can still have old rows while a refresh is queued.
    private inline fun <T> visible(
        tree: String,
        key: (T) -> String,
        name: (T) -> String? = { null },
        read: () -> List<T>,
    ): List<T> {
        if (tree != root) return emptyList()
        val available = mutableMapOf<String, SearchFile?>()
        return read().filter { result ->
            val uri = key(result)
            val file = if (available.containsKey(uri)) available[uri] else {
                stat(uri)?.takeIf { sealed(uri) == false }.also { available[uri] = it }
            }
            file != null && (name(result) ?: file.name) == file.name
        }.takeIf { tree == root }.orEmpty()
    }

    private fun refresh(tree: String) {
        val live = HashSet<String>()
        for (file in files(tree)) {
            if (root != tree) return
            live.add(file.uri)
            indexFile(tree, file, force = false)
        }
        if (root == tree) index.retainOnly(tree, live)
        synchronized(indexWrites) { index.scrub(now = true) }
    }

    private fun drainSaves(tree: String) {
        val batch = synchronized(guard) {
            if (root != tree) emptyList() else dirty.toList().also { dirty.clear() }
        }
        if (batch.isEmpty()) return
        for (uri in batch) {
            if (root != tree) return
            val file = stat(uri)
            if (file == null) index.remove(uri) else indexFile(tree, file, force = true)
        }
        synchronized(indexWrites) { index.scrub(now = false) }
        changed()
    }

    private fun indexFile(tree: String, file: SearchFile, force: Boolean) {
        val kind = DocumentKind.ofName(file.name) ?: return index.remove(file.uri)
        if (sealed(file.uri) != false) return index.remove(file.uri)
        if (!force && index.isCurrent(tree, file)) return
        val title = DocumentKind.stripSuffix(file.name)
        val body = runCatching {
            when (kind) {
                DocumentKind.MARKDOWN -> readMarkdown(file, title)
                DocumentKind.NOTE -> bundle(file.uri) { channel ->
                    val document = extractor.bundle(channel)
                    ExtractedNote(title, extractor.typed(document) + pdfInBundle(channel, document))
                }
                DocumentKind.PDF -> ExtractedNote(title, readPdf(file.uri))
                DocumentKind.SHEET -> ExtractedNote(title, extractor.sheet(readBytes(file.uri, 48 * 1024 * 1024)))
                DocumentKind.CANVAS -> ExtractedNote(title, emptyList())
            }
        }.onFailure { Log.w(TAG, "Could not extract ${kind.extension} search text", it) }.getOrNull()
        synchronized(indexWrites) {
            // Check again at commit time so a seal that purged the index cannot put this text back.
            if (root != tree || stat(file.uri) != file || sealed(file.uri) != false) return index.remove(file.uri)
            // A subsequent save or library scan retries a failed extraction.
            val stamp = if (body == null) file.copy(modified = 0) else file
            index.put(tree, stamp, body ?: ExtractedNote(title, emptyList()), kind == DocumentKind.NOTE || kind == DocumentKind.PDF)
        }
    }

    private fun layout(document: Document) = FlowLayout(measurer, MathRendering.Blocking).layout(
        document.flow, document.pages.map { it.flowBox(document) }, document.dpi,
        firstPage = if (document.pages.size > 1 && document.pages.first().cover) 1 else 0,
    )

    private fun readMarkdown(file: SearchFile, title: String): ExtractedNote {
        val source = com.xnotes.core.md.MarkdownSource(readBytes(file.uri, 8 * 1024 * 1024).toString(Charsets.UTF_8))
        return extractor.markdown(file.name, source).let {
            if (it.title == title) it else it.copy(passages = it.passages + NoteText(title, target = NoteText.Target.TITLE))
        }
    }

    private fun readPdf(uri: String): List<NoteText> = VaultPdfConsumers.acquire(uri).use {
        PdfExports.locked(uri) {
            withTemp(uri, ".pdf") { file ->
                FileInputStream(file).use { input ->
                    val embedded = embedded(input.channel)
                    if (embedded == null) pdfPages(file) else {
                        val document = extractor.bundle(embedded)
                        extractor.typed(document) + pdfInBundle(embedded, document)
                    }
                }
            }
        }
    }

    private fun pdfInBundle(channel: FileChannel, document: Document): List<NoteText> {
        val source = ZipTail.read(channel)?.entries?.firstOrNull { it.name == "assets/source.pdf" } ?: return emptyList()
        val temp = File.createTempFile("search-source-", ".pdf", context.cacheDir)
        return try {
            ZipTail.readEntry(channel, source.name) { input ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var remaining = source.size
                    while (remaining > 0) {
                        val got = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                        check(got > 0)
                        out.write(buffer, 0, got)
                        remaining -= got
                    }
                }
            }
            val pages = pdfPages(temp).groupBy { it.page }
            document.pages.flatMapIndexed { index, page ->
                pages[page.pdfPage].orEmpty().map { it.copy(page = index) }
            }
        } finally {
            temp.delete()
        }
    }

    private fun pdfPages(file: File): List<NoteText> = PdfiumDocument.open(file).use { pdf ->
        val ocr = PdfOcr(context)
        val cached = if (PdfOcr.folder(context).list().isNullOrEmpty()) emptyList() else {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val bytes = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(bytes)
                    if (count < 0) break
                    digest.update(bytes, 0, count)
                }
            }
            val key = digest.digest().joinToString("") { "%02x".format(it) }
            ocr.cached(key)?.let(ocr::pageText).orEmpty()
        }
        extractor.pdf(pdf.pageCount, { pdf.searchText(it, PdfPriority.WARM)?.text.orEmpty() }, cached)
    }

    private suspend fun recognizePending(tree: String) {
        val engine = model ?: return
        if (!engine.isReady()) return
        try {
            for (file in index.pendingInk(tree)) {
                if (root != tree) break
                if (synchronized(guard) { dirty.isNotEmpty() }) break
                if (!unchanged(file)) continue
                val pages = runCatching {
                    if (DocumentKind.ofName(file.name) == DocumentKind.PDF) {
                        PdfExports.locked(file.uri) {
                            bundle(file.uri) { channel ->
                                embedded(channel)?.let { extractor.bundle(it, includeInk = true).pages }.orEmpty()
                            }
                        }
                    } else bundle(file.uri) { extractor.bundle(it, includeInk = true).pages }
                }.getOrNull() ?: continue
                val recognized = recognizePages(tree, engine, pages) ?: continue
                synchronized(indexWrites) {
                    if (root == tree && unchanged(file) && synchronized(guard) { file.uri !in dirty }) {
                        index.putInk(file.uri, recognized)
                        if (recognized.isNotEmpty()) changed()
                    }
                }
            }
        } finally {
            engine.close()
        }
    }

    private suspend fun recognizePages(tree: String, engine: HandwritingEngine, pages: List<Page>): List<NoteText>? {
        return try {
            buildList {
                for ((page, content) in pages.withIndex()) {
                    val strokes = content.items.filterIsInstance<Stroke>()
                        .filter { it.sampleCount > 0 && it.cuts.isEmpty() }.map { stroke ->
                            InkStroke(List(stroke.sampleCount) { i ->
                                InkPoint(stroke.xAt(i), stroke.yAt(i), stroke.tAt(i).toLong())
                            })
                        }
                    for (line in InkLines.group(strokes)) {
                        if (root != tree || synchronized(guard) { dirty.isNotEmpty() }) return null
                        val text = engine.recognizeLine(line)
                        if (text.isNotBlank()) add(NoteText(text, page))
                    }
                }
            }
        } catch (failure: Exception) {
            Log.w(TAG, "Could not recognize handwriting for search", failure)
            null
        }
    }

    private fun unchanged(file: SearchFile): Boolean = stat(file.uri) == file && sealed(file.uri) == false

    private fun readBytes(uri: String, limit: Int): ByteArray =
        requireNotNull(resolver.openInputStream(Uri.parse(uri))).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= limit)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }

    private fun <T> bundle(uri: String, read: (FileChannel) -> T): T {
        val descriptor = requireNotNull(resolver.openFileDescriptor(Uri.parse(uri), "r"))
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            if (runCatching { input.channel.size() > 0 }.getOrDefault(false)) return read(input.channel)
        }
        return withTemp(uri, ".xnote") { temp -> FileInputStream(temp).use { read(it.channel) } }
    }

    private fun <T> withTemp(uri: String, suffix: String, read: (File) -> T): T {
        val temp = File.createTempFile("search-", suffix, context.cacheDir)
        return try {
            requireNotNull(resolver.openInputStream(Uri.parse(uri))).use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
            read(temp)
        } finally {
            temp.delete()
        }
    }

    private fun embedded(channel: FileChannel): FileWindow? = when (val result = XnotesPdf.inspect(channel)) {
        is XnotesPdf.Inspection.Ours -> XnotesPdf.embedded(channel, result)
        is XnotesPdf.Inspection.Appended -> XnotesPdf.embedded(FileWindow(channel, 0L, result.ownLength), result.own)
        is XnotesPdf.Inspection.Torn -> XnotesPdf.embedded(FileWindow(channel, 0L, result.ownLength), result.own)
        else -> null
    }

    private fun sealed(uri: String): Boolean? {
        val sealed = VaultFiles.isSealed(resolver, uri) ?: return null
        if (!sealed && DocumentKind.ofName(stat(uri)?.name.orEmpty()) == DocumentKind.PDF &&
            !VaultFiles.plainPdfAllowed(context, uri)
        ) return null
        return sealed
    }

    private fun files(root: String): Sequence<SearchFile> = sequence {
        val tree = Uri.parse(root)
        val folders = ArrayDeque<String>()
        val seen = HashSet<String>()
        folders.add(Saf.getTreeDocumentId(tree))
        while (folders.isNotEmpty()) {
            val parent = folders.removeLast()
            if (!seen.add(parent)) continue
            val children = Saf.buildChildDocumentsUriUsingTree(tree, parent)
            val files = requireNotNull(resolver.query(children, FILE_COLUMNS, null, null, null)).use { rows ->
                buildList {
                    while (rows.moveToNext()) {
                        val id = rows.getString(0) ?: continue
                        val name = rows.getString(1) ?: continue
                        if (name.startsWith('.')) continue
                        if (rows.getString(2) == Columns.MIME_TYPE_DIR) folders.add(id)
                        else if (DocumentKind.isDocument(name)) {
                            add(SearchFile(Saf.buildDocumentUriUsingTree(tree, id).toString(), name, rows.getLong(3), rows.getLong(4)))
                        }
                    }
                }
            }
            yieldAll(files)
        }
    }

    private fun stat(uri: String): SearchFile? = runCatching {
        resolver.query(Uri.parse(uri), STAT_COLUMNS, null, null, null)?.use { rows ->
            if (!rows.moveToFirst()) return@use null
            val name = rows.getString(0)?.takeUnless { it.startsWith('.') } ?: return@use null
            SearchFile(uri, name, rows.getLong(1), rows.getLong(2))
        }
    }.getOrNull()

    private fun inTree(root: String, document: String): String? = runCatching {
        val file = Uri.parse(document)
        val tree = Uri.parse(root)
        if (file.authority != tree.authority) return null
        val id = Saf.getDocumentId(file)
        val parent = Saf.getTreeDocumentId(tree)
        val granted = Saf.isTreeUri(file) && Saf.getTreeDocumentId(file) == parent
        if (!granted && !id.startsWith("$parent/")) return null
        if (id.removePrefix(parent).split('/').any { it.startsWith('.') }) return null
        Saf.buildDocumentUriUsingTree(tree, id).toString()
    }.getOrNull()

    private fun rescan(): Unit = synchronized(guard) {
        if (root == null) return@synchronized
        scan = true
        wake.trySend(Unit)
    }

    private fun changed() = _updates.update { it + 1 }

    companion object {
        private const val TAG = "xnotes.search"
        private val FILE_COLUMNS = arrayOf(
            Columns.COLUMN_DOCUMENT_ID, Columns.COLUMN_DISPLAY_NAME, Columns.COLUMN_MIME_TYPE,
            Columns.COLUMN_LAST_MODIFIED, Columns.COLUMN_SIZE,
        )
        private val STAT_COLUMNS = arrayOf(Columns.COLUMN_DISPLAY_NAME, Columns.COLUMN_LAST_MODIFIED, Columns.COLUMN_SIZE)
        @Volatile private var instance: NoteSearchIndexer? = null

        fun get(context: Context): NoteSearchIndexer = instance ?: synchronized(this) {
            instance ?: NoteSearchIndexer(context.applicationContext).also { instance = it }
        }

        /** Folder moves and copies change the set of files, but reuse every intact stamp. */
        fun libraryChanged(context: Context) {
            get(context).rescan()
        }

        fun handwritingReady(context: Context) {
            get(context).wake.trySend(Unit)
        }

        /**
         * Prevents an in-flight index extraction from restoring plaintext while a
         * PDF is sealed. A failed purge prevents the provider write.
         */
        internal fun <T> withSealedPrivacy(context: Context, uri: String, write: () -> T): T {
            val indexer = get(context)
            return synchronized(indexer.indexWrites) {
                fun purge() {
                    indexer.index.removeAliases(uri)
                    indexer.index.scrub(now = true, force = true)
                }
                purge()
                try {
                    write()
                } finally {
                    purge()
                    indexer.changed()
                }
            }
        }

        /** Purges cached plaintext immediately after the vault seals the document. IO. */
        fun forgetSealed(context: Context, uri: String) {
            val indexer = get(context)
            synchronized(indexer.indexWrites) {
                indexer.index.removeAliases(uri)
                // Drop the note's words from the old segments too, not only mark them deleted.
                runCatching { indexer.index.scrub(now = true) }
                    .onFailure { Log.w(TAG, "Could not merge the search index", it) }
                indexer.changed()
            }
        }

        fun saved(context: Context, uri: String) {
            get(context).enqueue(uri)
        }
    }
}
