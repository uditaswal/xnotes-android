package com.xnotes.ui

import android.net.Uri
import com.xnotes.R
import com.xnotes.core.md.Citation
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.MarkdownParser
import com.xnotes.core.text.Paragraph
import com.xnotes.core.util.DocumentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PREFS = "source_split"
private const val PINPOINT_KEY = "pinpoint"

/** How the citation under a quote reads; kept across sessions and used by every quote. */
internal var Editor.citationStyle: Citation.Pinpoint
    get() = runCatching {
        Citation.Pinpoint.valueOf(appContext.getSharedPreferences(PREFS, 0).getString(PINPOINT_KEY, null) ?: "")
    }.getOrDefault(Citation.Pinpoint.PAGE_PARA)
    set(value) {
        appContext.getSharedPreferences(PREFS, 0).edit().putString(PINPOINT_KEY, value.name).apply()
    }

/** The typed note open in the other pane of a split with this editor's PDF, if there is one. */
internal fun Editor.noteBesideTarget(): Editor? =
    tabs.strip.shown.mapNotNull { tabs.paneOf(it) }.firstOrNull { it !== this && it.noteOpen && it.openIsMarkdown }

/** The name of the PDF as a note can link to it: its file name, with the extension. */
private fun Editor.pdfLinkName(pdfUri: String): String {
    val name = displayNameOf(pdfUri) ?: shownName ?: appContext.getString(R.string.ux_document_fallback)
    return if (name.endsWith(".pdf", ignoreCase = true)) name else "$name.pdf"
}

/** The title of the note made for the PDF called [pdfName] when none is chosen. */
internal fun Editor.sourceNoteTitle(pdfName: String): String =
    appContext.getString(R.string.ux_source_note_title, DocumentKind.stripSuffix(pdfName))

/** The Markdown notes in the folder of the PDF at [pdfUri], as name and URI, by name. IO. */
internal fun Editor.notesBesidePdf(pdfUri: String): List<Pair<String, String>> {
    val tree = markdownNotes.treeOf(Uri.parse(pdfUri)) ?: browseRoot?.let(Uri::parse) ?: return emptyList()
    val parent = markdownNotes.parentId(pdfUri, tree) ?: browseRootDocId(tree.toString())
    return markdownNotes.children(tree, parent)
        .filter { !it.folder && it.name.endsWith(".md", ignoreCase = true) && !it.name.startsWith('.') }
        .sortedBy { it.name.lowercase() }
        .map { it.name to it.uri.toString() }
}

/** The note kept for [pdfUri], made beside it when it is not there yet; returns its URI. IO. */
private fun Editor.defaultSourceNote(pdfUri: String, pdfName: String): String? {
    val tree = markdownNotes.treeOf(Uri.parse(pdfUri)) ?: browseRoot?.let(Uri::parse) ?: return null
    val parent = markdownNotes.parentId(pdfUri, tree) ?: browseRootDocId(tree.toString())
    val title = sourceNoteTitle(pdfName)
    markdownNotes.children(tree, parent)
        .firstOrNull { !it.folder && it.name.equals("$title.md", ignoreCase = true) }
        ?.let { return it.uri.toString() }
    return createPlainMarkdown(tree.toString(), parent, title, "# $title\n\n")
}

/**
 * Opens a typed note beside the open PDF: [chosen] when given, else the note kept for this PDF (made on
 * first use). Side by side on wide screens and stacked on a phone held upright, by the split's own layout.
 * [then] gets the note's pane once it is showing.
 */
internal fun Editor.openNoteBeside(chosen: String? = null, then: ((Editor) -> Unit)? = null) {
    val pdfUri = currentUri ?: return
    val source = state.document
    val pdfName = shownName ?: displayNameOf(pdfUri) ?: return
    autosaveScope.launch {
        val uri = chosen ?: withContext(Dispatchers.IO) { runCatching { defaultSourceNote(pdfUri, pdfName) }.getOrNull() }
        if (currentUri != pdfUri || state.document !== source) return@launch
        if (uri == null) {
            say(string(R.string.source_split_failed))
            return@launch
        }
        invalidateExplorerTree()
        if (tabs.enabled) tabs.openBeside(uri) else tabs.openPair(pdfUri, uri, only = true)
        if (then != null) {
            repeat(80) {
                if (currentUri != pdfUri) return@launch
                val pane = noteBesideTarget()
                if (pane != null && pane.currentUri?.let { isSameDocument(it, uri) } == true) {
                    then(pane)
                    return@launch
                }
                delay(100)
            }
            say(string(R.string.source_split_failed))
        }
    }
}

/**
 * Quotes the PDF text selection into the note beside it: a block quote closed by a link to the page.
 * With no note beside yet, the PDF's own note is opened first.
 */
internal fun Editor.quoteSelectionToNote() {
    val sel = pdfText.selection ?: return
    val pdfUri = currentUri ?: return
    val name = pdfLinkName(pdfUri)
    val source = state.document
    val destination = noteBesideTarget()
    val note = destination?.state?.document
    val style = citationStyle
    readPdfTexts(sel.start.page..sel.end.page) { texts ->
        if (state.document !== source || currentUri != pdfUri || noteBesideTarget() !== destination ||
            destination?.state?.document !== note) {
            say(string(R.string.source_split_changed))
            return@readPdfTexts
        }
        val raw = sel.text { texts[it] }
        if (raw.isBlank()) return@readPdfTexts
        val first = texts[sel.start.page]
        val paragraph = first?.let { Citation.paragraphAt(it.text(), sel.start.index) }
        // The note page's own number, which the PDF it saves as shows, not the source PDF's.
        val page = sel.start.page + 1
        val markdown = Citation.quoteBlock(raw, name, page, paragraph, style)
        fun insert(target: Editor) {
            if (target.insertQuoteMarkdown(markdown)) {
                pdfText.clear()
                say(string(R.string.source_split_quoted))
            } else say(string(R.string.source_split_cannot_edit))
        }
        if (destination != null) insert(destination) else openNoteBeside(then = ::insert)
    }
}

/** Adds [markdown] to this typed note: at the caret while it is being typed in, else at the end. One undo step. */
internal fun Editor.insertQuoteMarkdown(markdown: String): Boolean {
    if (!openIsMarkdown || readOnly) return false
    val paras = MarkdownParser.parse(markdown, portable = true)
    if (paras.isEmpty()) return false
    if (flowText.active) {
        insertFlowParagraphs(paras)
        return true
    }
    val flow = state.document.flow
    // A table's last cell would swallow the quote, so an empty line goes between.
    val added: List<Paragraph> = if (flow.paragraphs.lastOrNull()?.table != null) listOf(Paragraph()) + paras else paras
    val cmd = FlowEditor(flow).insertParagraphs(flow.paragraphs.size, added)
    val last = flow.paragraphs.size + added.size - 1
    flowText.commitEdit(cmd, FlowPos(last, added.last().length))
    return true
}
