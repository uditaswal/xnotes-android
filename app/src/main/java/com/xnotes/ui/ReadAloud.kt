package com.xnotes.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.R
import com.xnotes.core.readaloud.ReadAloudPlan
import com.xnotes.core.readaloud.ReadAloudPlayer
import com.xnotes.core.readaloud.ReadBlock
import com.xnotes.core.readaloud.ReadSentence
import com.xnotes.core.readaloud.SpeechEngine
import com.xnotes.core.readaloud.SpeechVoice
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchResults
import com.xnotes.core.search.SearchTarget
import com.xnotes.core.search.SearchText
import com.xnotes.platform.AndroidSpeechEngine
import com.xnotes.platform.ReadAloudService
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a reading begins. */
internal sealed interface ReadStart {
    /** The first text on the page in view. */
    object CurrentPage : ReadStart

    /** The sentence holding PDF character [index] of note page [page]. */
    data class Pdf(val page: Int, val index: Int) : ReadStart

    /** The sentence holding char [offset] of typed paragraph [para]. */
    data class Flow(val para: Int, val offset: Int) : ReadStart
}

/**
 * Reading a note aloud: one reading at a time, for the whole app. It gathers the text (a PDF's
 * text layer or OCR words, the typed flow, text boxes), hands it to a [ReadAloudPlayer] sentence by
 * sentence, lights the sentence being read like a search match so the view follows it, and keeps
 * a [ReadAloudService] up so the voice goes on with the screen off. The mini player is
 * [ReadAloudPill]. Only voices installed on the phone are used.
 */
internal object ReadAloud {
    /** Makes the speech engine; a test swaps in one that makes no sound. */
    var engineFactory: (Context) -> SpeechEngine = { AndroidSpeechEngine(it) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loader: Job? = null
    private var vaultWatch: Job? = null
    private var privateReading = false
    private var player: ReadAloudPlayer? = null
    private var owner: Editor? = null
    private var ownerDocument: Any? = null
    private var blocks = ArrayList<ReadBlock>()
    private var lit: ReadSentence? = null
    private var tick by mutableIntStateOf(0)

    /** Getting the text; the pill shows it. */
    var loading by mutableStateOf(false)
        private set

    /** There was nothing to read. */
    var empty by mutableStateOf(false)
        private set

    val active: Boolean get() = tick >= 0 && (loading || player != null || empty)

    val playing: Boolean get() = tick >= 0 && player?.playing == true

    /** The sentence being read, for the pill and the notification. */
    val sentence: String get() = tick.let { player?.current?.text.orEmpty() }

    val rate: Float get() = tick.let { player?.rate ?: 1f }

    val voices: List<SpeechVoice> get() = tick.let { player?.voices.orEmpty() }

    /** No voice installed offline: the pill says how to add one. */
    val noVoice: Boolean get() = tick.let { player?.noVoice == true }

    val failed: Boolean get() = tick.let { player?.failed == true }

    /** The owner of the reading, to stop it when its document goes. */
    val editor: Editor? get() = owner

    fun notice(): ReadAloudService.Notice? {
        val p = player ?: return null
        val s = p.current ?: return null
        return if (privateReading) ReadAloudService.Notice("", "", p.playing)
        else ReadAloudService.Notice(owner?.title.orEmpty(), s.text, p.playing)
    }

    /** Starts reading [editor]'s note from [from], in place of any reading before. */
    fun start(editor: Editor, from: ReadStart = ReadStart.CurrentPage) {
        stop()
        owner = editor
        ownerDocument = editor.state.document
        loading = true
        empty = false
        val corpus = editor.librarySearchCorpus()
        val pdfKeys = corpus.pdfPages()
        val pageCount = maxOf(pdfKeys.size, 1)
        val typed = corpus.typedTexts().map {
            ReadBlock(it.pageOf(0).coerceIn(0, pageCount - 1), it.target, SearchText.of(it.source))
        }
        val startPage = when (from) {
            ReadStart.CurrentPage -> editor.state.currentPageIndex()
            is ReadStart.Pdf -> from.page
            is ReadStart.Flow -> typed.firstOrNull { it.target == SearchTarget.Flow(from.para) }?.page ?: 0
        }.coerceIn(0, pageCount - 1)
        val target: SearchTarget? = when (from) {
            ReadStart.CurrentPage -> null
            is ReadStart.Pdf -> SearchTarget.Pdf
            is ReadStart.Flow -> SearchTarget.Flow(from.para)
        }
        val sourceIndex = when (from) {
            ReadStart.CurrentPage -> 0
            is ReadStart.Pdf -> from.index
            is ReadStart.Flow -> from.offset
        }
        val mine = ArrayList<ReadBlock>()
        blocks = mine
        val uri = editor.shownUri
        // A password PDF's words stay out of the notification too.
        if (PdfPasswordSessions[editor.state.document]?.protection != null) privateReading = true
        loader = scope.launch {
            // Null when the file can't be read to tell: its words are kept out of the notification as a sealed note's are.
            val sealed = uri?.let { withContext(Dispatchers.IO) { VaultFiles.isSealed(editor.appContext.contentResolver, it) } }
            if (uri != null && sealed != false) privateReading = true
            if (uri != null && sealed == true) {
                val tree = VaultFiles.treeOf(android.net.Uri.parse(uri))
                if (tree == null || VaultSession.get(tree) == null) {
                    stop()
                    return@launch
                }
                vaultWatch = scope.launch {
                    VaultSession.unlockedRoot.first { it != tree }
                    if (owner === editor) stop()
                }
            }
            val sentences = ArrayList<ReadSentence>()

            /** Takes in the text of pages [from, to), as blocks and their sentences. Returns the new sentences. */
            suspend fun take(first: Int, to: Int): List<ReadSentence> {
                val pdf = withContext(Dispatchers.IO) {
                    (first until to).mapNotNull { page ->
                        val key = pdfKeys.getOrNull(page)?.takeIf { it >= 0 } ?: return@mapNotNull null
                        val text = runCatching { corpus.pdfText(key) }.getOrNull()
                        if (text == null || text.length == 0) null else ReadBlock(page, SearchTarget.Pdf, text)
                    }
                }
                val fresh = ArrayList<ReadSentence>()
                for (block in ReadAloudPlan.merge(pdf, typed.filter { it.page in first until to })) {
                    val found = ReadAloudPlan.sentences(mine.size, block)
                    mine += block
                    fresh += found
                }
                return fresh
            }

            var next = startPage
            var firstTo = minOf(pageCount, startPage + FIRST_PAGES)
            while (sentences.isEmpty() && next < pageCount) {
                sentences += take(next, firstTo)
                next = firstTo
                firstTo = minOf(pageCount, next + FIRST_PAGES)
            }
            if (owner !== editor) return@launch
            loading = false
            if (sentences.isEmpty()) {
                empty = true
                tick++
                return@launch
            }
            val at = ReadAloudPlan.startAt(mine, sentences, startPage, target, sourceIndex)
            val made = ReadAloudPlayer(engineFactory(editor.appContext)) { changed() }
            made.expectMore = next < pageCount
            player = made
            made.start(sentences.toList(), at)
            if (made.noVoice) return@launch // nothing will play; the pill says how to add a voice
            try {
                ReadAloudService.start(editor.appContext)
            } catch (_: RuntimeException) {
                stop()
                editor.say(editor.appContext.getString(R.string.read_aloud_start_failed))
                return@launch
            }
            while (next < pageCount && owner === editor) {
                val to = minOf(pageCount, next + MORE_PAGES)
                val fresh = take(next, to)
                next = to
                made.expectMore = next < pageCount
                made.append(fresh)
            }
        }
    }

    fun toggle() { player?.toggle() }

    fun back() { player?.previous() }

    fun forward() { player?.next() }

    fun cycleRate() { player?.let { it.setRate(ReadAloudPlayer.nextRate(it.rate)) } }

    /** The voice picked in the pill this session, by name; null is the system's own. */
    var pickedVoice by mutableStateOf<String?>(null)
        private set

    fun pickVoice(name: String?) {
        pickedVoice = name
        player?.setVoice(name)
    }

    /** Ends the reading and lets the view go back to what it showed. */
    fun stop() {
        pickedVoice = null
        loader?.cancel()
        loader = null
        vaultWatch?.cancel()
        vaultWatch = null
        privateReading = false
        val ed = owner
        val p = player
        player = null
        owner = null
        ownerDocument = null
        blocks = ArrayList()
        lit = null
        loading = false
        empty = false
        p?.stop()
        if (ed != null) {
            ed.showReadAloudHit(null, null)
            ReadAloudService.stop(ed.appContext)
        }
        tick++
    }

    /** Stops the reading if its note was closed or replaced. */
    fun checkDocument() {
        val ed = owner ?: return
        if (ed.state.document !== ownerDocument) stop()
    }

    /** Opens the system's text-to-speech settings, where an offline voice is added. */
    fun openVoiceSettings(context: Context) {
        val intents = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in intents) {
            if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
        owner?.say(context.getString(R.string.read_aloud_settings_missing))
    }

    private fun changed() {
        tick++
        val p = player ?: return
        highlight(p)
        val ed = owner ?: return
        // With no voice there is nothing playing to keep in front: the pill says how to add one.
        if (p.noVoice) return ReadAloudService.stop(ed.appContext)
        notice()?.let { ReadAloudService.update(ed.appContext, it) }
    }

    /** Lights the sentence being read, the way a search match is lit, and brings it into view. */
    private fun highlight(p: ReadAloudPlayer) {
        val ed = owner ?: return
        val s = p.current ?: return
        if (s === lit) return
        lit = s
        val b = blocks.getOrNull(s.block) ?: return
        val hit = SearchHit(b.page, b.target, b.text, s.start, s.end)
        val by = Array(maxOf(ed.state.document.pages.size, b.page + 1)) { emptyList<SearchHit>() }
        by[b.page] = listOf(hit)
        ed.showReadAloudHit(SearchResults(SearchQuery(QUERY), by, BooleanArray(by.size) { true }, 0, 0, true, false), hit)
    }

    private const val QUERY = "read aloud"

    /** Pages read before the voice starts, so it starts at once, then in larger lots behind it. */
    private const val FIRST_PAGES = 6
    private const val MORE_PAGES = 12
}

/** Reads from the start of the text selected on a PDF, or from the caret or selection in a typed note. */
internal fun Editor.readAloudFromSelection() {
    val pdf = pdfText.selection
    if (pdf != null) return ReadAloud.start(this, ReadStart.Pdf(pdf.start.page, pdf.start.index))
    val start = flowText.selection.normalized().start
    ReadAloud.start(this, ReadStart.Flow(start.para, start.offset))
}
