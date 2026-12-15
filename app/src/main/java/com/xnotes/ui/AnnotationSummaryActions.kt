package com.xnotes.ui

import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.R
import com.xnotes.core.geometry.Rect
import com.xnotes.core.md.PageLink
import com.xnotes.core.model.CommentThread
import com.xnotes.core.model.StickyItem
import com.xnotes.core.model.displayRects
import com.xnotes.core.pdf.AnnotationSummary
import com.xnotes.core.util.DocumentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SUMMARY_SEARCH_LIMIT = 4096

/** The name of the summary note of the PDF called [pdfName], without `.md`. */
internal fun annotationSummaryTitle(pdfName: String): String = DocumentKind.stripSuffix(pdfName) + " – notes"

/**
 * Writes the marks of the open PDF into `<PDF name> – notes.md` beside it, or brings that note up to
 * date when it is there, and offers to open it. The note is plain Markdown, so what the user typed
 * into it stays.
 */
internal fun Editor.summariseAnnotations(options: AnnotationSummary.Options) {
    val pdfUri = currentUri ?: return
    val pdfName = shownName ?: displayNameOf(pdfUri) ?: return
    val entries = AnnotationSummary.entries(pagesSnapshot())
    val count = AnnotationSummary.select(entries, options).size
    autosaveScope.launch {
        val made = withContext(Dispatchers.IO) { runCatching { writeSummaryNote(pdfUri, pdfName, entries, options) }.getOrNull() }
        if (made == null) {
            say(string(if (count == 0) R.string.annotation_summary_none else R.string.annotation_summary_failed))
        } else {
            invalidateExplorerTree()
            say(string(R.string.annotation_summary_done, count), string(R.string.open) to { openInPane?.invoke(made) ?: tabs.open(made) })
        }
    }
}

/** Creates or updates the summary note beside [pdfUri]; returns its URI, or null. IO. */
private fun Editor.writeSummaryNote(
    pdfUri: String,
    pdfName: String,
    entries: List<AnnotationSummary.Entry>,
    options: AnnotationSummary.Options,
): String? {
    val tree = markdownNotes.treeOf(Uri.parse(pdfUri)) ?: browseRoot?.let(Uri::parse) ?: return null
    val parent = markdownNotes.parentId(pdfUri, tree) ?: browseRootDocId(tree.toString())
    val title = annotationSummaryTitle(pdfName)
    val existing = markdownNotes.children(tree, parent).firstOrNull { !it.folder && it.name.equals("$title.md", ignoreCase = true) }
    if (existing == null) {
        if (AnnotationSummary.select(entries, options).isEmpty()) return null
        return createPlainMarkdown(tree.toString(), parent, title, AnnotationSummary.write(null, entries, pdfName, title, options))
    }
    val uri = existing.uri.toString()
    val source = markdownNotes.read(uri) ?: return null
    val text = AnnotationSummary.write(source.text, entries, pdfName, title, options)
    if (text == source.text) return uri
    if (!markdownNotes.write(uri, text, source.text)) return null
    com.xnotes.platform.NoteSearchIndexer.saved(appContext, uri)
    return uri
}

/**
 * Follows a `[[file.pdf#page=N]]` link written in the note at [origin]: finds the PDF beside the note
 * or anywhere below the notes folder, opens it, and moves to the page and its mark.
 */
internal suspend fun Editor.openPdfPageLink(origin: String, ref: PageLink.Ref) {
    val uri = withContext(Dispatchers.IO) { findPdfFor(origin, ref.target) }
    if (currentUri != origin) return
    if (uri == null) {
        say(string(R.string.markdown_link_unavailable))
        return
    }
    if (currentUri?.let { isSameDocument(it, uri) } == true) {
        jumpToPdfPage(ref)
        return
    }
    val pane = tabs.tabFor(uri)?.let { tabs.paneOf(it.id) }
    if (pane == null) tabs.pendingPdfPage = uri to ref else pane.jumpToPdfPage(ref)
    openInPane?.invoke(uri) ?: tabs.open(uri)
}

/** The file named [name] beside [origin] (or at the path [name] gives from it), else the first of that name below its tree. */
private fun Editor.findPdfFor(origin: String, name: String): String? {
    markdownNotes.relativeUri(origin, name)?.let { return it.toString() }
    val tree = markdownNotes.treeOf(Uri.parse(origin)) ?: return null
    val wanted = name.substringAfterLast('/')
    val queue = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
    var seen = 0
    while (queue.isNotEmpty() && seen < SUMMARY_SEARCH_LIMIT) {
        for (entry in markdownNotes.children(tree, queue.removeFirst())) {
            seen++
            if (entry.name.startsWith('.')) continue
            if (entry.folder) queue.addLast(entry.id)
            else if (entry.name.equals(wanted, ignoreCase = true)) return entry.uri.toString()
        }
    }
    return null
}

/** As [jumpToPdfPage], once a PDF that has only just opened has been laid out. */
internal fun Editor.jumpToPdfPageWhenReady(ref: PageLink.Ref) {
    autosaveScope.launch {
        var waited = 0
        while ((!state.didInitialFit || state.pageRects.isEmpty()) && waited < 60) {
            delay(50)
            waited++
        }
        jumpToPdfPage(ref)
    }
}

/** Moves the open PDF to the page of [ref] and, when it names a mark, scrolls that mark into view. */
internal fun Editor.jumpToPdfPage(ref: PageLink.Ref) {
    val pages = pagesSnapshot()
    if (pages.isEmpty()) return
    val index = pages.indexOfFirst { it.pdfPage == ref.pageIndex }.takeIf { it >= 0 } ?: ref.pageIndex.coerceIn(0, pages.lastIndex)
    goToPage(index)
    val page = pages[index]
    val rects = state.pageRects
    if (index !in rects.indices) return
    val mark = ref.mark ?: return
    val scale = state.document.dpi / 72.0
    val box: Rect? = page.markups.firstOrNull { it.id == mark }?.quads?.firstOrNull()
        ?.let { q -> page.displayRects(Rect.ltrb(q.left * scale, q.top * scale, q.right * scale, q.bottom * scale)).firstOrNull() }
        ?.let { state.fromPageSpaceRect(index, it) }
        ?: page.items.firstNotNullOfOrNull { item ->
            val anchor = when {
                item is StickyItem && item.id == mark -> item.anchor
                item is CommentThread && item.id == mark -> item.anchor
                else -> null
            }
            anchor?.let { state.fromPageSpace(index, it) }?.let { Rect(it.x, it.y, 0.0, 0.0) }
        }
    if (box != null) {
        state.scrollIntoView(box, 56 * state.devicePxPerDp)
        afterView()
    }
}
