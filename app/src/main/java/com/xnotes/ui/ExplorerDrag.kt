package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.xnotes.core.util.ExplorerMoveSource
import com.xnotes.core.util.canDropExplorerEntries
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal data class ExplorerDestination(val id: String, val ancestors: Set<String> = emptySet())

internal class ExplorerDragState {
    class Spot {
        var coordinates: LayoutCoordinates? = null
        var entry: BrowseEntry? = null
        var destination: ExplorerDestination? = null
        var onHold: (() -> Unit)? = null
        var onSelect: (() -> Unit)? = null
        var priority = 0

        fun contains(point: Offset): Boolean =
            coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.contains(point) == true
    }

    class ScrollArea {
        var coordinates: LayoutCoordinates? = null
        var scroll: ScrollableState? = null
        var top = 0f
        var horizontal = false
    }

    val spots = LinkedHashSet<Spot>()
    val areas = LinkedHashSet<ScrollArea>()
    var position by mutableStateOf<Offset?>(null)
        private set
    var entries by mutableStateOf<List<BrowseEntry>>(emptyList())
        private set
    var hovered by mutableStateOf<Spot?>(null)
        private set
    private var sources = emptyList<ExplorerMoveSource>()
    private var moved = false

    fun lift(editor: Editor, carried: List<BrowseEntry>, point: Offset) {
        entries = carried
        sources = carried.map { ExplorerMoveSource(editor.browseDocId(it.documentUri), it.parentDocId, it.isDir) }
        position = point
    }

    fun update(point: Offset, movedNow: Boolean = false) {
        position = point
        moved = moved || movedNow
        hovered = if (moved) hit(point)?.takeIf { spot ->
            spot.destination?.let { canDropExplorerEntries(sources, it.id, it.ancestors) }
                ?: (spot.onHold != null)
        } else null
    }

    fun hit(point: Offset): Spot? {
        var hit: Spot? = null
        for (spot in spots) {
            if (spot.priority >= (hit?.priority ?: Int.MIN_VALUE) && spot.contains(point)) hit = spot
        }
        return hit
    }

    fun clear() {
        position = null
        hovered = null
        entries = emptyList()
        sources = emptyList()
        moved = false
    }
}

internal val LocalExplorerDrag = staticCompositionLocalOf<ExplorerDragState?> { null }

@Composable
internal fun ExplorerDragSurface(
    editor: Editor,
    root: String,
    selection: (BrowseEntry) -> List<BrowseEntry>,
    onDrop: (List<BrowseEntry>, String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val drag = remember(root) { ExplorerDragState() }
    val selectionNow by rememberUpdatedState(selection)
    val dropNow by rememberUpdatedState(onDrop)
    val haptics = LocalHapticFeedback.current
    val band = with(LocalDensity.current) { 64.dp.toPx() }
    val lift = with(LocalDensity.current) { 38.dp.toPx() }
    var coordinates by remember(root) { mutableStateOf<LayoutCoordinates?>(null) }
    val hovered = drag.hovered
    LaunchedEffect(hovered) {
        if (hovered != null) {
            delay(600)
            hovered.onHold?.invoke()
        }
    }
    LaunchedEffect(drag.position != null) {
        while (true) {
            delay(16)
            val point = drag.position ?: break
            // Scroll the innermost eligible area on each axis.
            for (horizontal in listOf(false, true)) {
                val area = drag.areas.lastOrNull {
                    it.horizontal == horizontal &&
                        it.coordinates?.takeIf { c -> c.isAttached }?.boundsInWindow()?.contains(point) == true
                } ?: continue
                val bounds = area.coordinates?.boundsInWindow() ?: continue
                val start = if (horizontal) bounds.left else bounds.top + area.top
                val end = if (horizontal) bounds.right else bounds.bottom
                val axis = if (horizontal) point.x else point.y
                if (axis !in start..end) continue
                val edge = minOf(band, (end - start) / 3f)
                if (edge <= 0f) continue
                val speed = ((axis - end + edge) / edge).coerceIn(0f, 1f) -
                    ((start + edge - axis) / edge).coerceIn(0f, 1f)
                if (speed != 0f) area.scroll?.scrollBy(speed * band / 4f)
            }
            drag.update(point)
        }
    }
    CompositionLocalProvider(LocalExplorerDrag provides drag) {
        Box(modifier.onGloballyPositioned { coordinates = it }.pointerInput(drag, haptics) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val origin = coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val spot = drag.hit(origin.localToWindow(down.position)) ?: return@awaitEachGesture
                val entry = spot.entry ?: return@awaitEachGesture
                val held = try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            // A tile or row under the finger is clickable, so it has already consumed the
                            // touch-down; only leaving the slop, lifting, or a second finger ends the wait.
                            if (change == null || !change.pressed ||
                                event.changes.count { it.pressed } != 1 ||
                                (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                            ) return@withTimeout false
                        }
                        @Suppress("UNREACHABLE_CODE")
                        false
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    true
                }
                if (!held || !origin.isAttached || !spot.contains(origin.localToWindow(down.position))) return@awaitEachGesture

                val picked = selectionNow(entry)
                drag.lift(editor, picked, origin.localToWindow(down.position))
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                var travelled = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed } || !origin.isAttached) break
                        change.consume()
                        travelled = travelled || (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                        drag.update(origin.localToWindow(change.position), travelled)
                        if (!change.pressed) {
                            val target = drag.hovered?.destination
                            if (target != null) {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                dropNow(picked, target.id)
                            } else if (!travelled) spot.onSelect?.invoke()
                            break
                        }
                    }
                } finally {
                    drag.clear()
                }
            }
        }) {
            content()
            val position = drag.position
            val origin = coordinates
            if (position != null && origin?.isAttached == true && drag.entries.isNotEmpty()) {
                val local = origin.windowToLocal(position)
                ExplorerDragPreview(
                    drag.entries,
                    Modifier.zIndex(20f).absoluteOffset {
                        val x = (local.x + 12.dp.toPx()).coerceIn(0f, (origin.size.width - 220.dp.toPx()).coerceAtLeast(0f))
                        val y = (local.y - lift).coerceIn(0f, (origin.size.height - 48.dp.toPx()).coerceAtLeast(0f))
                        IntOffset(x.roundToInt(), y.roundToInt())
                    },
                )
            }
        }
    }
}

@Composable
internal fun Modifier.explorerDragSpot(
    entry: BrowseEntry? = null,
    destination: ExplorerDestination? = null,
    priority: Int = 0,
    onHold: (() -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
): Modifier {
    val drag = LocalExplorerDrag.current ?: return this
    val spot = remember(drag, entry?.documentUri, destination?.id) { ExplorerDragState.Spot() }
    spot.entry = entry
    spot.destination = destination
    spot.priority = priority
    spot.onHold = onHold
    spot.onSelect = onSelect
    DisposableEffect(drag, spot) {
        drag.spots.add(spot)
        onDispose { drag.spots.remove(spot); spot.coordinates = null }
    }
    val highlight = if (drag.hovered === spot && priority >= 0) {
        val palette = LocalPalette.current
        val accent = palette.accent.toComposeColor()
        Modifier.drawWithContent {
            drawRect(accent.copy(alpha = 0.18f))
            drawContent()
            val stroke = 2.dp.toPx()
            drawRect(accent, Offset(stroke / 2, stroke / 2),
                androidx.compose.ui.geometry.Size((size.width - stroke).coerceAtLeast(0f), (size.height - stroke).coerceAtLeast(0f)),
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        }
    } else Modifier
    return this.onGloballyPositioned { spot.coordinates = it }.then(highlight)
}

/**
 * Makes this node something that can be picked up with a long press and dropped on a folder. [onTap]
 * runs when the press is released without moving, which Home uses to start a selection.
 */
@Composable
internal fun Modifier.explorerDragSource(entry: BrowseEntry, priority: Int = 0, onTap: (() -> Unit)? = null): Modifier =
    explorerDragSpot(entry = entry, priority = priority, onSelect = onTap)

/**
 * Makes this node a folder that dragged entries can land on. It lights up while one is over it, and after
 * 600 ms of hovering [onHover] runs, which opens a closed folder so its children can be reached.
 */
@Composable
internal fun Modifier.explorerDropTarget(
    destination: ExplorerDestination,
    priority: Int = 2,
    onHover: (() -> Unit)? = null,
): Modifier = explorerDragSpot(destination = destination, priority = priority, onHold = onHover)

@Composable
internal fun Modifier.explorerDragScroll(
    scroll: ScrollableState,
    top: Dp = 0.dp,
    horizontal: Boolean = false,
): Modifier {
    val drag = LocalExplorerDrag.current ?: return this
    val area = remember(drag, scroll) { ExplorerDragState.ScrollArea() }
    area.scroll = scroll
    area.top = with(LocalDensity.current) { top.toPx() }
    area.horizontal = horizontal
    DisposableEffect(drag, area) {
        drag.areas.add(area)
        onDispose { drag.areas.remove(area) }
    }
    return this.onGloballyPositioned { area.coordinates = it }
}

@Composable
private fun ExplorerDragPreview(items: List<BrowseEntry>, modifier: Modifier) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val first = items.first()
    Row(
        modifier.widthIn(max = 220.dp).shadow(10.dp, shape).clip(shape).background(palette.surface.toComposeColor())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(kindIcon(entryKind(first)), null, Modifier.size(18.dp), tint = palette.accent.toComposeColor())
        Text(first.name, Modifier.weight(1f, fill = false), color = palette.text.toComposeColor(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(items.size.toString(), Modifier.background(palette.selectionBackground.toComposeColor(), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp), color = palette.selectionForeground.toComposeColor())
    }
}
