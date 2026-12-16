package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.CommentMessage
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private val MarkerSize = 30.dp
private val MarkerGap = 4.dp

/**
 * Speech-bubble markers in the margin beside each page, and the sheets for the open thread and a
 * comment being written. Taps outside a marker fall through to the page.
 */
@Composable
internal fun CommentLayer(editor: Editor) {
    val session = editor.comments
    // Reading these refreshes the markers when the view scrolls, zooms or the note changes.
    editor.stickies.viewportVersion
    editor.contentVersion
    val version = session.version
    if (!editor.openIsMarkdown) PageMarkers(editor, version) else TypedMarkers(editor)
    val rows = remember(editor.state.document, version, editor.contentVersion, session.sidecar) { editor.commentRows() }
    session.open?.let { id ->
        val row = rows.firstOrNull { it.id == id }
        if (row == null) session.open = null else ThreadSheet(editor, row)
    }
    session.draft?.let { draft -> DraftSheet(editor, draft.quote) }
}

@Composable
private fun PageMarkers(editor: Editor, @Suppress("UNUSED_PARAMETER") version: Int) {
    val state = editor.state
    val found = editor.pageComments()
    if (found.isEmpty()) return
    val density = LocalDensity.current
    val size = with(density) { MarkerSize.toPx() }
    val gap = with(density) { MarkerGap.toPx() }
    val visible = state.visiblePageRange() ?: return
    Box(Modifier.fillMaxSize()) {
        for ((index, group) in found.groupBy { it.page }) {
            if (index !in visible) continue
            val rect = state.pageRects.getOrNull(index) ?: continue
            val edge = state.contentToViewport(com.xnotes.core.geometry.Pt(rect.right, rect.top)).x
            val x = minOf(edge + gap.toDouble(), state.viewportW - size.toDouble() - gap.toDouble()).coerceAtLeast(0.0)
            var lastBottom = -Double.MAX_VALUE
            for (c in group.sortedBy { it.item.anchor.y }) {
                val at = state.contentToViewport(state.fromPageSpace(index, c.item.anchor))
                val y = maxOf(at.y - size / 2, lastBottom + gap)
                lastBottom = y + size
                if (y + size < state.insetTop || y > state.viewportH - state.insetBottom) continue
                CommentMarker(
                    c.item.resolved, c.item.preview, c.item.content.messages.size,
                    Modifier.absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) },
                ) { editor.comments.open = c.item.id }
            }
        }
    }
}

/**
 * The same markers for a typed note: each thread sits in the right margin level with the words it is about,
 * found by its quote in the text as it is now. A thread whose words are gone, or folded away, shows none.
 */
@Composable
private fun TypedMarkers(editor: Editor) {
    val session = editor.comments
    val state = editor.state
    val uri = state.document.path
    androidx.compose.runtime.LaunchedEffect(state.document, uri) { editor.loadSidecar() }
    if (uri == null || session.sidecarFor != uri || session.sidecar.isEmpty()) return
    val flow = editor.liveFlow
    val text = remember(state.document, editor.contentVersion, session.version) { flow.plainText() }
    val placed = remember(text, session.sidecar) {
        session.sidecar.mapNotNull { t -> com.xnotes.core.comments.CommentAnchoring.locate(text, t.anchor)?.let { t to it } }
            .sortedBy { it.second }
    }
    if (placed.isEmpty()) return
    val density = LocalDensity.current
    val size = with(density) { MarkerSize.toPx() }.toDouble()
    val gap = with(density) { MarkerGap.toPx() }.toDouble()
    val page = state.pageRects.getOrNull(0)
    val edge = page?.let { state.contentToViewport(com.xnotes.core.geometry.Pt(it.right, it.top)).x }
        ?: state.viewportW.toDouble()
    val x = minOf(edge + gap, state.viewportW - size - gap).coerceAtLeast(0.0)
    Box(Modifier.fillMaxSize()) {
        var lastBottom = -Double.MAX_VALUE
        for ((thread, at) in placed) {
            val pos = flow.posAtGlobal(at)
            val line = editor.taskLineAnchor(pos.para, pos.offset) ?: continue
            val y = maxOf(line.top + line.h / 2 - size / 2, lastBottom + gap)
            lastBottom = y + size
            if (y + size < state.insetTop || y > state.viewportH - state.insetBottom) continue
            CommentMarker(
                thread.resolved, thread.anchor.quote, thread.messages.size,
                Modifier.absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) },
            ) { session.open = thread.id }
        }
    }
}

@Composable
private fun CommentMarker(resolved: Boolean, preview: String, count: Int, modifier: Modifier, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val label = stringResource(R.string.comment_marker_description, preview)
    Box(
        modifier.size(MarkerSize).testTag("comment-marker").semantics { contentDescription = label }
            .clip(CircleShape)
            .background(if (resolved) palette.panel.toComposeColor() else accent)
            .border(1.dp, if (resolved) palette.border.toComposeColor() else accent, CircleShape)
            .clickable(role = Role.Button, onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (resolved) palette.textDim.toComposeColor() else palette.selectionForeground.toComposeColor()
        Icon(if (resolved) XnotesIcons.check else XnotesIcons.note, null, Modifier.size(16.dp), tint = tint)
        if (count > 1 && !resolved) Text("$count", color = tint, fontSize = 9.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 3.dp, bottom = 1.dp))
    }
}

@Composable
private fun DraftSheet(editor: Editor, quote: String) {
    var text by remember { mutableStateOf("") }
    val post = { editor.postDraft(text) }
    val typed = editor.openIsMarkdown
    val uri = editor.state.document.path
    if (typed) androidx.compose.runtime.LaunchedEffect(editor.state.document, uri) { editor.loadSidecar() }
    val ready = !typed || (uri != null && editor.comments.sidecarFor == uri)
    // A scrim tap or Back would otherwise throw away what was typed without a word.
    var confirmDiscard by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (text.isBlank()) {
            editor.comments.draft = null
        } else {
            confirmDiscard = true
        }
    }
    if (confirmDiscard) {
        SheetDialog(
            title = stringResource(R.string.ux_comment_discard_title),
            onDismiss = { confirmDiscard = false },
            foot = {
                DialogButtons {
                    DialogButton(stringResource(R.string.sheet_keep_editing)) { confirmDiscard = false }
                    DialogButton(stringResource(R.string.discard), ButtonKind.DESTROY) {
                        confirmDiscard = false
                        editor.comments.draft = null
                    }
                }
            },
        )
    }
    SheetDialog(
        title = stringResource(R.string.comment_add),
        onDismiss = leave,
        foot = { ConfirmButtons(stringResource(R.string.comment_post), leave, enabled = ready && text.isNotBlank(), onConfirm = post) },
    ) {
        if (quote.isNotBlank()) Quote(quote)
        DialogField(text, { text = it.take(com.xnotes.core.model.CommentThread.MAX_TEXT) }, placeholder = stringResource(R.string.comment_hint), lines = 4, autoFocus = true)
    }
}

@Composable
private fun ThreadSheet(editor: Editor, row: CommentRow) {
    var reply by remember(row.id) { mutableStateOf("") }
    val palette = LocalPalette.current
    val send = { editor.replyToComment(row.id, reply); reply = "" }
    SheetDialog(
        title = stringResource(R.string.comments_title),
        onDismiss = { editor.comments.open = null },
        foot = {
            if (!editor.readOnly) {
                DialogButtons {
                    DialogButton(stringResource(R.string.comment_delete), ButtonKind.DISCARD) { editor.deleteComment(row.id) }
                    DialogButton(stringResource(if (row.resolved) R.string.comment_reopen else R.string.comment_resolve), ButtonKind.CHOICE) {
                        editor.setCommentResolved(row.id, !row.resolved)
                    }
                }
            }
            DialogButtons {
                DialogButton(stringResource(R.string.comment_close)) { editor.comments.open = null }
            }
        },
    ) {
        Column(Modifier.testTag("comment-thread"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (row.resolved) Text(stringResource(R.string.comment_resolved_badge), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            if (row.quote.isNotBlank()) Quote(row.quote)
            for (m in row.messages) Message(m)
            if (!editor.readOnly) {
                DialogField(reply, { reply = it.take(com.xnotes.core.model.CommentThread.MAX_TEXT) }, placeholder = stringResource(R.string.comment_reply_hint), lines = 2)
                DialogButtons { DialogButton(stringResource(R.string.comment_reply), ButtonKind.CONFIRM, reply.isNotBlank(), send) }
            }
        }
    }
}

@Composable
private fun Quote(text: String) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Box(Modifier.size(3.dp, 18.dp).clip(CircleShape).background(palette.accent.toComposeColor()))
        Text(text, Modifier.padding(start = 8.dp), color = palette.textDim.toComposeColor(), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Message(m: CommentMessage) {
    val palette = LocalPalette.current
    val date = remember(m.created) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(m.created)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.comment_byline, m.author, date), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        Text(m.text, color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Normal)
    }
}

/** The side panel's Comments tab: open threads first, resolved ones below. */
@Composable
internal fun CommentsPanel(editor: Editor) {
    val session = editor.comments
    val typed = editor.openIsMarkdown
    // The file is read when the note (or its name) changes; an edit only re-finds the quotes in memory, after a pause.
    val uri = editor.state.document.path
    if (typed) androidx.compose.runtime.LaunchedEffect(editor.state.document, uri) { editor.loadSidecar() }
    if (typed) androidx.compose.runtime.LaunchedEffect(editor.state.document, editor.contentVersion) {
        kotlinx.coroutines.delay(500)
        editor.reanchorSidecar()
    }
    val rows = remember(editor.state.document, session.version, session.sidecar, editor.contentVersion) { editor.commentRows() }
    if (rows.isEmpty()) {
        EmptyHint(stringResource(R.string.comment_empty))
        return
    }
    val (resolved, open) = rows.partition { it.resolved }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().testTag("comments-list")) {
        commentSection(editor, R.string.comment_open_section, open)
        commentSection(editor, R.string.comment_resolved_section, resolved)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.commentSection(editor: Editor, title: Int, rows: List<CommentRow>) {
    if (rows.isEmpty()) return
    item(key = "h$title") {
        Text(stringResource(title), Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 12.sp)
    }
    items(rows.size, key = { rows[it].id }) { i -> CommentRowView(editor, rows[i]) }
}

@Composable
private fun CommentRowView(editor: Editor, row: CommentRow) {
    val palette = LocalPalette.current
    val first = row.messages.firstOrNull()
    Row(
        Modifier.fillMaxWidth().clickable { editor.openComment(row) }.padding(horizontal = 14.dp, vertical = 8.dp).testTag("comment-row"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (row.resolved) XnotesIcons.check else XnotesIcons.note, null, Modifier.size(16.dp).padding(top = 2.dp), tint = palette.accent.toComposeColor())
        Column(Modifier.weight(1f)) {
            if (row.quote.isNotBlank()) Text(row.quote, color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(first?.text.orEmpty(), color = palette.text.toComposeColor(), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val extra = row.messages.size - 1
            val sub = buildString {
                first?.let { append(it.author) }
                if (extra > 0) append(" · ").append(editor.appContext.getString(R.string.comment_replies, extra))
                if (row.lost) append(" · ").append(editor.appContext.getString(R.string.comment_lost))
            }
            Text(sub, color = palette.textDim.toComposeColor(), fontSize = 11.sp, maxLines = 1)
        }
        row.page?.let { Text(stringResource(R.string.page_n, it + 1), color = palette.textDim.toComposeColor(), fontSize = 12.sp) }
    }
}
