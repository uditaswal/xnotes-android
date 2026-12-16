package com.xnotes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.R
import com.xnotes.core.comments.CommentAnchoring
import com.xnotes.core.comments.TextAnchor
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddItem
import com.xnotes.core.history.Command
import com.xnotes.core.history.EraseItems
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.CommentContent
import com.xnotes.core.model.CommentMessage
import com.xnotes.core.model.CommentThread
import com.xnotes.core.model.Page
import com.xnotes.core.model.displayRects
import com.xnotes.format.CommentSidecar
import com.xnotes.format.SidecarThread
import com.xnotes.platform.CommentSidecarStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/** A comment about to be written: where it will sit and what it is about. */
internal data class CommentDraft(val page: Int, val anchor: Pt, val target: Rect?, val quote: String, val text: TextAnchor? = null)

/** One thread as the list and the thread sheet see it, whether it lives in a page or in a sidecar. */
internal data class CommentRow(
    val id: String,
    val quote: String,
    val messages: List<CommentMessage>,
    val resolved: Boolean,
    val page: Int?,
    val lost: Boolean = false,
    val order: Int = 0,
)

/** The open thread, the comment being composed and the sidecar of an open typed note belong to the pane. */
internal class CommentEditorState {
    var open by mutableStateOf<String?>(null)
    var draft by mutableStateOf<CommentDraft?>(null)
    var version by mutableIntStateOf(0)
        private set
    var sidecar by mutableStateOf<List<SidecarThread>>(emptyList())
        private set
    var sidecarFor by mutableStateOf<String?>(null)
        private set
    var sidecarText: String = ""

    fun changed() { version++ }

    fun setSidecar(uri: String?, threads: List<SidecarThread>) {
        sidecarFor = uri
        sidecar = threads
        version++
    }
}

private class CommentEdit(
    private val item: CommentThread,
    private val before: CommentContent,
    private val after: CommentContent,
) : Command {
    override fun redo() { item.content = after }
    override fun undo() { item.content = before }
    override fun touched(locate: (CanvasItem) -> Page?) = emptyList<Pair<Page, CanvasItem>>()
}

internal data class PageComment(val page: Int, val owner: Page, val item: CommentThread)

internal val Editor.commentAuthor: String
    get() = preferences.commentAuthor.trim().ifBlank { appContext.getString(R.string.comment_author_you) }

internal fun Editor.pageComments(): List<PageComment> =
    pagesSnapshot().flatMapIndexed { index, page -> page.items.filterIsInstance<CommentThread>().map { PageComment(index, page, it) } }

/** Every thread of the open note, in reading order. Typed notes read their sidecar. */
internal fun Editor.commentRows(): List<CommentRow> =
    if (openIsMarkdown) {
        val text = comments.sidecarText
        comments.sidecar.takeIf { comments.sidecarFor == state.document.path }.orEmpty().mapIndexed { i, t ->
            val at = CommentAnchoring.locate(text, t.anchor)
            CommentRow(t.id, t.anchor.quote, t.messages, t.resolved, null, lost = at == null, order = at ?: Int.MAX_VALUE - i)
        }.sortedBy { it.order }
    } else {
        pageComments().mapIndexed { i, c ->
            CommentRow(c.item.id, c.item.quote, c.item.content.messages, c.item.resolved, c.page, order = i)
        }
    }

private fun Editor.newMessage(text: String) = CommentMessage(commentAuthor, System.currentTimeMillis(), text.trim().take(CommentThread.MAX_TEXT))

/** Comment on the PDF text selection: the pin goes beside the first line, the quote is the selected words. */
internal fun Editor.commentOnPdfSelection() {
    val sel = pdfText.selection ?: return
    readPdfTexts(sel.start.page..sel.end.page) { texts ->
        pdfText.clear()
        val index = sel.start.page
        val page = pageAt(index) ?: return@readPdfTexts
        val text = texts[index] ?: return@readPdfTexts
        val s = state.document.dpi / 72.0
        val boxes = sel.quads(index, text).flatMap { q ->
            page.displayRects(Rect(q.left * s, q.top * s, (q.right - q.left) * s, (q.bottom - q.top) * s))
        }
        val target = boxes.reduceOrNull { a, b -> a.union(b) }
        val quote = sel.text { texts[it] }.take(CommentThread.MAX_TEXT)
        beginComment(index, page, target, quote)
    }
}

/** Comment on the selected ink, shapes or pictures: the target is their box on the page. */
internal fun Editor.commentOnInkSelection() {
    val (index, box) = controller.selectionOnPage() ?: return
    val page = pageAt(index) ?: return
    beginComment(index, page, box, "")
}

private fun Editor.beginComment(index: Int, page: Page, target: Rect?, quote: String) {
    val edge = state.footprint(page)
    val y = (target?.top ?: edge.top).coerceIn(edge.top, edge.bottom)
    comments.draft = CommentDraft(index, Pt(edge.right - 20.0, y), target, quote)
}

/** Comment on the selected words of a typed note, pinned by quote and context in the sidecar. */
internal fun Editor.commentOnFlowSelection() {
    val sel = flowText.selection.normalized()
    if (sel.collapsed || !openIsMarkdown) return
    val flow = liveFlow
    val text = flow.plainText()
    val anchor = CommentAnchoring.anchorFor(text, flow.globalOffset(sel.start), flow.globalOffset(sel.end))
    if (anchor.quote.isBlank()) return
    comments.draft = CommentDraft(0, Pt(0.0, 0.0), null, anchor.quote, anchor)
}

internal fun Editor.postDraft(textValue: String) {
    val draft = comments.draft ?: return
    if (textValue.isBlank() || readOnly) return
    if (openIsMarkdown && (comments.sidecarFor == null || comments.sidecarFor != state.document.path)) return
    comments.draft = null
    val message = newMessage(textValue)
    if (openIsMarkdown) {
        val anchor = draft.text ?: return
        val thread = SidecarThread(java.util.UUID.randomUUID().toString(), anchor, listOf(message))
        saveSidecar(comments.sidecar + thread)
        comments.open = thread.id
        return
    }
    val page = pageAt(draft.page) ?: return
    val item = CommentThread(draft.anchor, draft.target, draft.quote, content = CommentContent(listOf(message)))
    applyStickyEdit(AddItem(page, item))
    comments.open = item.id
    comments.changed()
}

internal fun Editor.replyToComment(id: String, textValue: String) {
    if (textValue.isBlank() || readOnly) return
    val message = newMessage(textValue)
    changeThread(id) { it.copy(messages = (it.messages + message).takeLast(CommentThread.MAX_MESSAGES)) }
}

internal fun Editor.setCommentResolved(id: String, resolved: Boolean) {
    if (readOnly) return
    changeThread(id) { it.copy(resolved = resolved) }
}

private fun Editor.changeThread(id: String, change: (CommentContent) -> CommentContent) {
    if (openIsMarkdown) {
        saveSidecar(comments.sidecar.map { t ->
            if (t.id != id) t else change(CommentContent(t.messages, t.resolved)).let { t.copy(messages = it.messages, resolved = it.resolved) }
        })
        return
    }
    val item = pageComments().firstOrNull { it.item.id == id }?.item ?: return
    applyStickyEdit(CommentEdit(item, item.content, change(item.content)))
    comments.changed()
}

internal fun Editor.deleteComment(id: String) {
    if (readOnly) return
    comments.open = null
    if (openIsMarkdown) {
        // The comment file is outside the note's undo history, so the message offers the way back.
        val uri = state.document.path
        val removed = comments.sidecar.firstOrNull { it.id == id } ?: return
        saveSidecar(comments.sidecar.filterNot { it.id == id })
        say(string(R.string.comment_deleted), string(R.string.undo) to {
            if (state.document.path == uri && comments.sidecar.none { it.id == id }) saveSidecar(comments.sidecar + removed)
        })
        return
    }
    val found = pageComments().firstOrNull { it.item.id == id } ?: return
    applyStickyEdit(EraseItems(listOf(found.owner to found.item)))
    comments.changed()
}

/** Scroll to a thread and open it. */
internal fun Editor.openComment(row: CommentRow) {
    sidebarVisible = false
    comments.open = row.id
    if (openIsMarkdown) {
        // Found in the text as it is now: the last load or save may be several edits old.
        val flow = liveFlow
        val at = CommentAnchoring.locate(flow.plainText(), comments.sidecar.firstOrNull { it.id == row.id }?.anchor ?: return)
        at?.let { jumpToMarkdownParagraph(flow.posAtGlobal(it).para) }
        return
    }
    val found = pageComments().firstOrNull { it.item.id == row.id } ?: return
    val index = pageIndexOf(found.owner)
    if (index < 0) return
    goToPage(index)
    if (state.pageRects.getOrNull(index) != null) {
        val at = state.fromPageSpace(index, found.item.anchor)
        state.scrollIntoView(Rect(at.x, at.y, 0.0, 0.0), 56 * state.devicePxPerDp)
        afterView()
    }
}

private val sidecarLock = CommentSidecarStore.lockObject
private val commentWrites = kotlinx.coroutines.sync.Mutex()

/** Reads the open typed note's sidecar and re-anchors it against the text; called when the Comments tab shows. */
internal suspend fun Editor.loadSidecar() {
    val uri = state.document.path ?: return
    if (!openIsMarkdown) return
    val text = liveFlow.plainText()
    val document = state.document
    val version = comments.version
    val threads = commentWrites.withLock {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            synchronized(sidecarLock) { CommentSidecarStore(appContext, markdownNotes).read(uri) }
        }
    }
    if (state.document !== document || state.document.path != uri || comments.version != version) return
    if (threads == null) {
        comments.setSidecar(null, emptyList())
        say(string(R.string.comment_read_failed))
        return
    }
    val moved = CommentSidecar.reanchor(text, threads).map { it.first }
    comments.sidecarText = text
    comments.setSidecar(uri, moved)
}

/**
 * The note at [noteUri] was just renamed from [oldName]: its comment file takes the new name too, off the
 * main thread, and the open note's comments are read again once it has. Main thread.
 */
internal fun Editor.renameComments(noteUri: String, oldName: String) {
    autosaveScope.launch {
        val ok = commentWrites.withLock {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                CommentSidecarStore(appContext, markdownNotes).renamed(noteUri, oldName)
            }
        }
        if (ok && state.document.path == noteUri) loadSidecar()
    }
}

/** Re-finds the open typed note's threads in its text as it is now, in memory only, after an edit. Main thread. */
internal fun Editor.reanchorSidecar() {
    val uri = state.document.path ?: return
    if (!openIsMarkdown || comments.sidecarFor != uri) return
    val text = liveFlow.plainText()
    if (text == comments.sidecarText) return
    comments.sidecarText = text
    comments.setSidecar(uri, CommentSidecar.reanchor(text, comments.sidecar).map { it.first })
}

private fun Editor.saveSidecar(threads: List<SidecarThread>) {
    val uri = state.document.path ?: return
    if (comments.sidecarFor != uri) return
    // Anchors follow the text as it is now, so a later edit re-finds the quote by its context.
    val text = liveFlow.plainText()
    val fresh = CommentSidecar.reanchor(text, threads).map { it.first }
    comments.sidecarText = text
    comments.setSidecar(uri, fresh)
    autosaveScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        val ok = commentWrites.withLock {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                synchronized(sidecarLock) { CommentSidecarStore(appContext, markdownNotes).write(uri, fresh) }
            }
        }
        if (!ok) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { say(string(R.string.comment_save_failed)) }
    }
}
