package com.xnotes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.canvas.StickyLayout
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddItem
import com.xnotes.core.history.Command
import com.xnotes.core.history.EraseItems
import com.xnotes.core.model.Page
import com.xnotes.core.model.StickyColor
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import com.xnotes.platform.StickyWidgetLink

/** The open card and its current typing burst belong to the pane. */
internal class StickyEditorState {
    var current by mutableStateOf<StickyItem?>(null)
        private set
    var focusOnOpen = false
        private set
    var viewportVersion by mutableIntStateOf(0)
        private set
    var canvasVersion by mutableIntStateOf(0)
        private set
    var canvasPanel by mutableStateOf(false)

    private var typing: StickyEdit? = null
    private var typingTitle = false

    fun show(note: StickyItem, focus: Boolean = false) {
        typing = null
        focusOnOpen = focus
        current = note
    }

    fun close() {
        typing = null
        current = null
    }

    fun viewChanged() { viewportVersion++ }
    fun canvasChanged() { canvasVersion++ }

    fun type(item: StickyItem, text: String, apply: (Command?) -> Unit) =
        changeText(item, text, title = false, apply = apply)

    fun rename(item: StickyItem, title: String, apply: (Command?) -> Unit) =
        changeText(item, title, title = true, apply = apply)

    private fun changeText(item: StickyItem, value: String, title: Boolean, apply: (Command?) -> Unit) {
        val content = item.content
        if (item.locked || current !== item || value.length > (if (title) StickyItem.MAX_TITLE else StickyItem.MAX_TEXT)) return
        if (value == (if (title) content.title else content.text)) return
        val next = if (title) content.copy(title = value) else content.copy(text = value)
        val burst = typing.takeIf { typingTitle == title }
        if (burst == null) {
            val edit = StickyEdit(item, content, next)
            typing = edit
            typingTitle = title
            apply(edit)
        } else {
            burst.after = next
            burst.redo()
            apply(null)
        }
    }

    fun recolor(item: StickyItem, color: StickyColor, apply: (Command?) -> Unit) {
        if (item.locked || color == item.content.color) return
        typing = null
        apply(StickyEdit(item, item.content, item.content.copy(color = color)))
    }
}

private class StickyEdit(
    private val item: StickyItem,
    private val before: StickyContent,
    var after: StickyContent,
) : Command {
    override fun redo() { item.content = after }
    override fun undo() { item.content = before }
    override fun touched(locate: (com.xnotes.core.model.CanvasItem) -> Page?) = emptyList<Pair<Page, com.xnotes.core.model.CanvasItem>>()
}

internal class StickyMove(
    private val item: StickyItem,
    private val before: Pt,
    private val after: Pt,
    private val moved: () -> Unit = {},
) : Command {
    override fun redo() { item.anchor = after; moved() }
    override fun undo() { item.anchor = before; moved() }
    override fun touched(locate: (com.xnotes.core.model.CanvasItem) -> Page?) = emptyList<Pair<Page, com.xnotes.core.model.CanvasItem>>()
}

internal data class PageSticky(val page: Int, val owner: Page, val item: StickyItem)

internal fun Editor.pageStickies(): List<PageSticky> =
    pagesSnapshot().flatMapIndexed { index, page -> page.items.filterIsInstance<StickyItem>().map { PageSticky(index, page, it) } }

internal fun Editor.insertSticky(content: Pt = state.viewportToContent(state.clearCenter())) {
    if (!canAddSticky) return
    val (index, point) = state.pagePointAt(content) ?: return
    val page = pageAt(index) ?: return
    val item = StickyItem(point, stickyAuthor)
    applyStickyEdit(AddItem(page, item))
    stickies.show(item, focus = true)
}

internal fun Editor.openPageSticky(sticky: PageSticky) {
    val index = pageIndexOf(sticky.owner)
    if (index < 0 || sticky.owner.items.none { it === sticky.item }) return
    goToPage(index)
    if (state.pageRects.getOrNull(index) != null) {
        val at = state.fromPageSpace(index, sticky.item.anchor)
        state.scrollIntoView(Rect(at.x, at.y, 0.0, 0.0), 56 * state.devicePxPerDp)
        afterView()
    }
    stickies.show(sticky.item)
}

internal fun Editor.movePageSticky(sticky: PageSticky, delta: Pt, verticalOnly: Boolean) {
    if (readOnly || sticky.item.locked) return
    val index = pageIndexOf(sticky.owner)
    if (index < 0 || state.pageRects.getOrNull(index) == null) return
    val before = sticky.item.anchor
    val view = state.contentToViewport(state.fromPageSpace(index, before))
    val next = state.toPageSpace(index, state.viewportToContent(Pt(view.x + if (verticalOnly) 0.0 else delta.x, view.y + delta.y)))
    val after = StickyLayout.clamp(next, state.footprint(sticky.owner))
    if (after != before) applyStickyEdit(StickyMove(sticky.item, before, after))
}

internal fun Editor.deletePageSticky(sticky: PageSticky) {
    if (readOnly || sticky.item.locked || pageIndexOf(sticky.owner) < 0) return
    stickies.close()
    applyStickyEdit(EraseItems(listOf(sticky.owner to sticky.item)))
}

internal fun Editor.revealWidgetSticky(link: StickyWidgetLink) {
    val id = link.stickyId ?: return
    if (canvasOpen) {
        val note = infinite.document.items.filterIsInstance<StickyItem>().firstOrNull { it.id == id } ?: return
        infinite.openCanvasSticky(note)
    } else {
        val notes = pageStickies()
        val note = notes.firstOrNull { it.page == link.page && it.item.id == id }
            ?: notes.firstOrNull { it.item.id == id }
        note?.let(::openPageSticky)
    }
}
