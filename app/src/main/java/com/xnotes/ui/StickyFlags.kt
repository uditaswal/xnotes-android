package com.xnotes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.StickyLayout
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.infinite.EraseCanvasItems
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import com.xnotes.platform.StickyWidgetLink
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.roundToInt

private val FlagHeight = 44.dp
private val FlagGap = 4.dp
private val CompactFlag = 42.dp
private val LabelledFlag = 112.dp

private data class Flag(
    val item: StickyItem,
    val content: StickyContent,
    val page: PageSticky?,
    val y: Double,
)

private data class FlagLane(val left: Double, val right: Double, val top: Double, val bottom: Double, val flags: List<Flag>)

@Composable
internal fun StickySurface(editor: Editor, surface: @Composable (Modifier) -> Unit) {
    val notes = remember(editor, editor.contentVersion) { editor.pageStickies() }
    val byPage = remember(notes) { notes.groupBy { it.page } }
    StickySurface(hasNotes = notes.isNotEmpty(), surface = surface) { drawingWidth, fullWidth, height, compact, desired ->
        editor.stickies.viewportVersion
        val state = editor.state
        val top = state.insetTop
        val bottom = height - state.insetBottom
        val drawable = state.drawablePageRange()
        val visible = state.visibleContentRect()
        val visiblePages = state.pageRects.withIndex().mapNotNull { (index, rect) ->
            if (index !in drawable || !rect.intersects(visible)) return@mapNotNull null
            val a = state.contentToViewport(rect.topLeft)
            val b = state.contentToViewport(Pt(rect.right, rect.bottom))
            index to Rect.fromPoints(a, b)
        }
        val lanes = visiblePages.mapNotNull { (index, rect) ->
            val pageNotes = byPage[index] ?: return@mapNotNull null
            val left = rect.right.coerceIn(0.0, drawingWidth)
            val nextPage = visiblePages.asSequence().map { it.second }
                .filter { it.left >= rect.right && it.top < rect.bottom && it.bottom > rect.top }
                .minOfOrNull { it.left } ?: fullWidth
            val room = minOf(fullWidth, nextPage) - left
            val flagLeft = if (room >= compact) left else drawingWidth
            val width = if (flagLeft == drawingWidth || room >= desired) desired else compact
            val flags = pageNotes.map { note ->
                val anchor = state.contentToViewport(state.fromPageSpace(index, note.item.anchor))
                Flag(note.item, note.item.content, note, anchor.y)
            }
            val laneTop = maxOf(top, rect.top)
            val laneBottom = minOf(bottom, rect.bottom)
            // When a whole page is smaller than one hit target, give its flags a slot beside it.
            val minimum = minOf(compact, (bottom - top).coerceAtLeast(0.0))
            val fittedTop = laneTop.coerceAtMost(bottom - minimum).coerceAtLeast(top)
            FlagLane(flagLeft, flagLeft + width, fittedTop, maxOf(laneBottom, fittedTop + minimum), flags)
        }
        StickyFlags(
            lanes = lanes,
            session = editor.stickies,
            readOnly = editor.readOnly,
            bookmarksOpen = editor.sidebarVisible && editor.sidePanelTab == SidePanelTab.BOOKMARKS,
            onMove = { flag, delta, vertical -> flag.page?.let { editor.movePageSticky(it, delta, vertical) } },
            apply = editor::applyStickyEdit,
            onDelete = { flag -> flag.page?.let(editor::deletePageSticky) },
            onCopy = { item -> com.xnotes.canvas.ItemClipboard.copySticky(item, editor.state.document.dpi, editor.state.document) },
            onPaste = { flag ->
                flag.page?.let { note ->
                    val index = editor.pageIndexOf(note.owner)
                    if (index >= 0) editor.pasteItemsAt(editor.state.fromPageSpace(index, note.item.anchor))
                }
            },
            widgetLink = { flag ->
                editor.shownUri?.takeIf { editor.stickyWidgetAllowed }?.let { StickyWidgetLink(it, flag.item.id, flag.page?.page) }
            },
        )
    }
}

@Composable
internal fun StickySurface(editor: InfiniteEditor, surface: @Composable (Modifier) -> Unit) {
    val notes = remember(editor, editor.stickies.canvasVersion) { editor.document.items.filterIsInstance<StickyItem>() }
    StickySurface(hasNotes = notes.isNotEmpty(), surface = surface) { drawingWidth, fullWidth, height, _, _ ->
        editor.stickies.viewportVersion
        val viewport = editor.viewport
        val top = viewport.insetTop
        val bottom = height - viewport.insetBottom
        val flags = notes.mapNotNull { note ->
            val position = viewport.contentToViewport(note.anchor)
            if (position.y !in top..bottom && editor.stickies.current !== note) return@mapNotNull null
            Flag(note, note.content, null, position.y)
        }
        StickyFlags(
            lanes = listOf(FlagLane(drawingWidth, fullWidth, top, bottom, flags)),
            session = editor.stickies,
            readOnly = false,
            onMove = { flag, delta, vertical ->
                val note = flag.item
                val before = note.anchor
                val dx = if (vertical) 0.0 else delta.x / viewport.zoom
                val after = Pt(before.x + dx, before.y + delta.y / viewport.zoom)
                if (!note.locked && before != after) {
                    editor.applyStickyEdit(StickyMove(note, before, after) { editor.document.itemChanged(note) })
                }
            },
            apply = editor::applyStickyEdit,
            onDelete = { flag ->
                editor.stickies.close()
                editor.applyStickyEdit(EraseCanvasItems.capture(editor.document, listOf(flag.item)))
            },
            onCopy = { item -> com.xnotes.canvas.ItemClipboard.copySticky(item, editor.document.dpi, editor.document) },
            onPaste = { flag -> editor.pasteItemsAt(flag.item.anchor) },
            widgetLink = { flag -> editor.document.path?.let { StickyWidgetLink(it, flag.item.id) } },
        )
    }
}

/** The edge stays outside the drawing surface even when the page is zoomed past the viewport. */
@Composable
private fun StickySurface(
    hasNotes: Boolean,
    surface: @Composable (Modifier) -> Unit,
    overlay: @Composable (Double, Double, Double, Double, Double) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gutter = when {
            !hasNotes -> 0.dp
            maxWidth >= 600.dp -> LabelledFlag
            else -> CompactFlag
        }
        val density = LocalDensity.current
        val widthDp = maxWidth
        val heightDp = maxHeight
        Box(Modifier.fillMaxSize().background(LocalPalette.current.desk.toComposeColor())) {
            surface(Modifier.fillMaxSize().padding(end = gutter))
            if (hasNotes) {
                with(density) {
                    overlay((widthDp - gutter).toPx().toDouble(), widthDp.toPx().toDouble(), heightDp.toPx().toDouble(),
                        CompactFlag.toPx().toDouble(), gutter.toPx().toDouble())
                }
            }
        }
    }
}

/** Lanes sharing physical space pack together, including facing pages using the same viewport edge. */
private fun mergeLanes(lanes: List<FlagLane>): List<FlagLane> {
    val result = mutableListOf<FlagLane>()
    for (lane in lanes) {
        var merged = lane
        val iterator = result.iterator()
        while (iterator.hasNext()) {
            val other = iterator.next()
            if (other.left >= merged.right || other.right <= merged.left || other.top >= merged.bottom || other.bottom <= merged.top) continue
            merged = FlagLane(
                maxOf(other.left, merged.left), maxOf(other.right, merged.right),
                minOf(other.top, merged.top), maxOf(other.bottom, merged.bottom),
                other.flags + merged.flags,
            )
            iterator.remove()
        }
        result.add(merged)
    }
    return result
}

@Composable
private fun StickyFlags(
    lanes: List<FlagLane>,
    session: StickyEditorState,
    readOnly: Boolean,
    bookmarksOpen: Boolean = false,
    onMove: (Flag, Pt, Boolean) -> Unit,
    apply: (com.xnotes.core.history.Command?) -> Unit,
    onDelete: (Flag) -> Unit,
    onCopy: (StickyItem) -> Unit,
    onPaste: (Flag) -> Unit,
    widgetLink: (Flag) -> StickyWidgetLink?,
) {
    val density = LocalDensity.current
    val height = with(density) { FlagHeight.toPx().toDouble() }
    val gap = with(density) { FlagGap.toPx().toDouble() }
    val current = session.current
    val open = lanes.asSequence().flatMap { it.flags.asSequence() }.firstOrNull { it.item === current }
    var cardAt: IntOffset? = null
    for (lane in mergeLanes(lanes)) {
        val sorted = lane.flags.sortedBy { it.y }
        val slots = StickyLayout.pack(sorted.map { it.y }, lane.top, lane.bottom, height, gap)
        val width = with(density) { (lane.right - lane.left).toFloat().toDp() }
        fun at(y: Double) = IntOffset(lane.left.roundToInt(), y.roundToInt())
        slots.tops.forEachIndexed { index, top ->
            val flag = sorted[index]
            val position = at(top)
            if (flag.item === current) cardAt = position
            key(flag.item) {
                PageFlag(
                    flag, width >= LabelledFlag - 1.dp,
                    canMove = !readOnly && !flag.item.locked,
                    onOpen = { session.show(flag.item) },
                    onMove = { onMove(flag, it, true) },
                    onCopy = { onCopy(flag.item) },
                    onPaste = if (!readOnly) ({ onPaste(flag) }) else null,
                    modifier = Modifier.absoluteOffset { position }.size(width, FlagHeight),
                )
            }
        }
        slots.overflowTop?.let { y ->
            val position = at(y)
            val hidden = sorted.drop(slots.tops.size)
            if (hidden.any { it.item === current }) cardAt = position
            Box(Modifier.absoluteOffset { position }.size(CompactFlag, FlagHeight), contentAlignment = Alignment.Center) {
                var menu by remember { mutableStateOf(false) }
                ToolbarIcon(XnotesIcons.more, stringResource(R.string.sticky_more_flags, hidden.size)) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (flag in hidden) {
                        MenuItem(stickyPreview(flag.item), XnotesIcons.bookmark) {
                            menu = false
                            session.show(flag.item)
                        }
                    }
                }
            }
        }
        if (cardAt == null && current != null && lane.flags.any { it.item === current }) {
            cardAt = at(lane.top)
        }
    }
    if (open != null) cardAt?.let { at ->
        key(open.item) {
            StickyCard(
                item = open.item,
                content = open.content,
                at = at,
                focusOnOpen = session.focusOnOpen,
                readOnly = readOnly || open.item.locked,
                bookmarksOpen = bookmarksOpen,
                onDismiss = session::close,
                onCopy = { onCopy(open.item); session.close() },
                onText = { session.type(open.item, it, apply) },
                onTitle = { session.rename(open.item, it, apply) },
                onColor = { session.recolor(open.item, it, apply) },
                onMove = { onMove(open, it, false) },
                onDelete = { onDelete(open) },
                widgetLink = widgetLink(open),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageFlag(
    flag: Flag,
    labelled: Boolean,
    canMove: Boolean,
    onOpen: () -> Unit,
    onMove: (Pt) -> Unit,
    onCopy: () -> Unit,
    onPaste: (() -> Unit)?,
    modifier: Modifier,
) {
    var menu by remember(flag.item) { mutableStateOf(false) }
    val paper = flag.content.color.paper.toComposeColor()
    val preview = stickyPreview(flag.item)
    val label = stringResource(R.string.sticky_flag_description, preview)
    var dy by remember { mutableStateOf(0f) }
    val move = rememberUpdatedState(onMove)
    val drag = if (canMove) Modifier.pointerInput(flag.item) {
        detectDragGestures(
            onDragStart = { dy = 0f },
            onDragCancel = { dy = 0f },
            onDragEnd = {
                move.value(Pt(0.0, dy.toDouble()))
                dy = 0f
            },
        ) { change, delta -> change.consume(); dy += delta.y }
    } else Modifier
    Box(
        modifier.testTag("sticky-flag").semantics { contentDescription = label }
            .then(drag).combinedClickable(role = Role.Button, onClick = onOpen, onLongClick = { menu = true })
            .graphicsLayer { translationY = dy }.padding(end = 3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val shape = RoundedCornerShape(topEnd = 7.dp, bottomEnd = 7.dp)
        Box(Modifier.fillMaxSize().padding(vertical = 7.dp).shadow(2.dp, shape).background(paper, shape)) {
            Text(
                if (labelled) preview else "",
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 7.dp, end = 12.dp),
                color = StickyInk, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Canvas(Modifier.align(Alignment.TopEnd).size(10.dp)) {
                drawPath(Path().apply {
                    moveTo(0f, 0f)
                    lineTo(0f, size.height)
                    lineTo(size.width, size.height)
                    close()
                }, StickyInk.copy(alpha = 0.15f))
            }
            if (!labelled) Icon(
                XnotesIcons.bookmarkFilled, null, tint = StickyInk.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.Center).size(16.dp),
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            MenuItem(stringResource(R.string.copy), XnotesIcons.copy) {
                menu = false
                onCopy()
            }
            if (onPaste != null && com.xnotes.canvas.ItemClipboard.clip != null) {
                MenuItem(stringResource(R.string.paste_here), XnotesIcons.paste) {
                    menu = false
                    onPaste()
                }
            }
        }
    }
}
