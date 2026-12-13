package com.xnotes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellAlignment
import com.xnotes.core.sheet.CellNumberFormat
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.Sheet
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.floor

/** Prefix widths let the viewport jump directly to a visible column. */
internal class SheetColumns(widths: Map<Int, Double>) {
    private val offsets = DoubleArray(CellAddress.COLUMNS + 1).apply {
        for (i in 0 until CellAddress.COLUMNS) this[i + 1] = this[i] + (widths[i] ?: Sheet.DEFAULT_WIDTH)
    }
    val width get() = offsets.last()
    operator fun get(column: Int) = offsets[column]
    fun at(x: Double): Int {
        val index = offsets.binarySearch(x)
        return (if (index >= 0) index else -index - 2).coerceIn(0, CellAddress.COLUMNS - 1)
    }
}

internal data class SheetCamera(val x: Double = 0.0, val y: Double = 0.0, val zoom: Float = 1f)

internal class SheetViewport(
    val columns: SheetColumns,
    val camera: SheetCamera,
    val size: IntSize,
    private val density: Float,
) {
    val scale = density * camera.zoom
    val gutter = density * 54
    val header = density * 32
    val bounds = Rect(gutter, header, maxOf(gutter, size.width.toFloat()), maxOf(header, size.height.toFloat()))
    val rows: IntRange
        get() = if (bounds.height <= 0) IntRange.EMPTY else
            rowAt(camera.y)..rowAt(camera.y + bounds.height / scale)
    val visibleColumns: IntRange
        get() = if (bounds.width <= 0) IntRange.EMPTY else
            columns.at(camera.x)..columns.at(camera.x + bounds.width / scale)

    fun left(column: Int) = gutter + ((columns[column] - camera.x) * scale).toFloat()
    fun top(row: Int) = header + ((row * ROW_HEIGHT - camera.y) * scale).toFloat()

    fun rect(at: CellAddress) = Rect(left(at.column), top(at.row), left(at.column + 1), top(at.row + 1))
    fun handle(at: CellAddress) = rect(at).bottomRight

    fun cell(point: Offset): CellAddress = CellAddress(
        rowAt(camera.y + (point.y.coerceIn(bounds.top, bounds.bottom) - header) / scale),
        columns.at(camera.x + (point.x.coerceIn(bounds.left, bounds.right) - gutter) / scale),
    )

    fun resizeColumn(point: Offset): Int? {
        if (point.y >= header || point.x < gutter) return null
        val at = cell(point).column
        val nearest = if (abs(point.x - left(at)) < abs(point.x - left(at + 1))) at - 1 else at
        return nearest.takeIf { it >= 0 && abs(point.x - left(it + 1)) <= density * 11 }
    }

    fun move(centroid: Offset, pan: Offset, zoom: Float): SheetCamera {
        val nextZoom = (camera.zoom * zoom).coerceIn(0.6f, 2.4f)
        val nextScale = nextZoom * density
        val x = centroid.x - gutter
        val y = centroid.y - header
        return constrained(SheetCamera(
            camera.x + x / scale - (x + pan.x) / nextScale,
            camera.y + y / scale - (y + pan.y) / nextScale,
            nextZoom,
        ))
    }

    fun jump(address: CellAddress) = constrained(camera.copy(x = columns[address.column], y = address.row * ROW_HEIGHT))

    fun constrained(next: SheetCamera): SheetCamera {
        val nextScale = next.zoom * density
        val endX = (columns.width - bounds.width / nextScale).coerceAtLeast(0.0)
        val endY = (CellAddress.ROWS * ROW_HEIGHT - bounds.height / nextScale).coerceAtLeast(0.0)
        return next.copy(x = next.x.coerceIn(0.0, endX), y = next.y.coerceIn(0.0, endY))
    }

    private fun rowAt(y: Double) = floor(y / ROW_HEIGHT).toInt().coerceIn(0, CellAddress.ROWS - 1)

    companion object { private const val ROW_HEIGHT = 34.0 }
}

internal data class SheetResize(val column: Int, val width: Double)

@Composable
internal fun SheetGrid(
    view: SheetViewport,
    cells: Map<CellAddress, SheetDisplayCell>,
    selected: CellAddress,
    fillTarget: CellAddress?,
    resizing: SheetResize?,
    onCamera: (SheetCamera) -> Unit,
    onSelect: (CellAddress) -> Unit,
    onEdit: () -> Unit,
    onFillPreview: (CellAddress?) -> Unit,
    onFill: (CellAddress) -> Unit,
    onResizePreview: (SheetResize?) -> Unit,
    onResize: (SheetResize) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer(cacheSize = 512)
    val currentView by rememberUpdatedState(view)
    val currentSelection by rememberUpdatedState(selected)
    val panCamera by rememberUpdatedState(onCamera)
    val select by rememberUpdatedState(onSelect)
    val edit by rememberUpdatedState(onEdit)
    val fillPreview by rememberUpdatedState(onFillPreview)
    val fill by rememberUpdatedState(onFill)
    val resizePreview by rememberUpdatedState(onResizePreview)
    val resize by rememberUpdatedState(onResize)
    val foreground = palette.text.toComposeColor()
    val muted = palette.textDim.toComposeColor()
    val border = palette.paperBorder.toComposeColor()
    val accent = palette.accent.toComposeColor()
    val header = palette.surfaceHi.toComposeColor()
    val selectedLabel = stringResource(R.string.sheet_grid_cell, selected.toString(), cells[selected]?.result?.display().orEmpty())

    Canvas(modifier.semantics {
        contentDescription = selectedLabel
        onClick { onEdit(); true }
    }.pointerInput(density) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = down.position
            val origin = currentView
            val source = currentSelection
            val isFill = origin.bounds.contains(origin.handle(source) - Offset(0.5f, 0.5f)) &&
                (start - origin.handle(source)).getDistance() <= density * 15
            val column = origin.resizeColumn(start)
            val startWidth = column?.let { origin.columns[it + 1] - origin.columns[it] }
            var translated = Offset.Zero
            var moved = false
            var multiple = false
            var target: CellAddress? = null
            var width: SheetResize? = null
            var camera = origin.camera
            var cancelled = false
            try {
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) { cancelled = true; break }
                    val fingers = event.changes.count { it.pressed }
                    if (fingers == 0) break
                    val pan = event.calculatePan()
                    translated += pan
                    if (fingers > 1) multiple = true
                    if (!moved) moved = multiple || translated.getDistance() > viewConfiguration.touchSlop
                    if (!moved) continue
                    val point = event.changes.first { it.pressed }.position
                    val frame = SheetViewport(origin.columns, camera, origin.size, density)
                    when {
                        column != null && startWidth != null && !multiple -> {
                            width = SheetResize(column, (startWidth + (point.x - start.x) / frame.scale)
                                .coerceIn(Sheet.MIN_WIDTH, Sheet.MAX_WIDTH))
                            resizePreview(width)
                        }
                        isFill && !multiple -> {
                            target = frame.cell(point)
                            fillPreview(target)
                        }
                        else -> {
                            if (width != null) { width = null; resizePreview(null) }
                            if (target != null) { target = null; fillPreview(null) }
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (centroid.x.isFinite() && centroid.y.isFinite()) {
                                camera = frame.move(centroid, pan, event.calculateZoom())
                                panCamera(camera)
                            }
                        }
                    }
                    event.changes.forEach { it.consume() }
                } while (true)
                if (!cancelled) {
                    val destination = target
                    val finalWidth = width
                    when {
                        destination != null -> fill(destination)
                        finalWidth != null -> resize(finalWidth)
                        !moved && origin.bounds.contains(start) -> {
                            val at = origin.cell(start)
                            if (at == source) edit() else select(at)
                        }
                    }
                }
            } finally {
                if (target != null) fillPreview(null)
                if (width != null) resizePreview(null)
            }
        }
    }) {
        val bounds = view.bounds
        val rows = view.rows
        val columns = view.visibleColumns
        val bodyStyle = TextStyle(fontSize = (13 * view.camera.zoom).sp, color = foreground)
        val headerStyle = TextStyle(fontSize = 11.sp, color = muted, fontWeight = FontWeight.Medium)
        fun label(text: String, rect: Rect, style: TextStyle, align: CellAlignment) {
            val padding = 7.dp.toPx()
            val max = floor(rect.width - padding * 2).toInt()
            if (text.isEmpty() || max <= 0) return
            val layout = measurer.measure(text, style, overflow = TextOverflow.Ellipsis, softWrap = false,
                maxLines = 1, constraints = Constraints(maxWidth = max.coerceAtMost(32_000)))
            val x = when (align) {
                CellAlignment.CENTER -> rect.left + (rect.width - layout.size.width) / 2f
                CellAlignment.RIGHT -> rect.right - layout.size.width - padding
                else -> rect.left + padding
            }
            clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                drawText(layout, topLeft = Offset(x, rect.top + (rect.height - layout.size.height) / 2f))
            }
        }
        val hairline = 1.dp.toPx()
        clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
            val active = view.rect(selected)
            fillTarget?.let {
                val end = view.rect(it)
                val left = minOf(active.left, end.left)
                val top = minOf(active.top, end.top)
                drawRect(accent.copy(alpha = 0.13f), Offset(left, top),
                    Size(maxOf(active.right, end.right) - left, maxOf(active.bottom, end.bottom) - top))
            }
            for (row in rows) {
                val y = view.top(row + 1)
                drawLine(border, Offset(bounds.left, y), Offset(bounds.right, y), hairline)
            }
            for (column in columns) {
                val x = view.left(column + 1)
                drawLine(border, Offset(x, bounds.top), Offset(x, bounds.bottom), hairline)
            }
            for (row in rows) for (column in columns) {
                val at = CellAddress(row, column)
                val cell = cells[at] ?: continue
                val format = cell.content.format
                val align = if (format.alignment == CellAlignment.AUTO && cell.result is CellValue.Number) CellAlignment.RIGHT
                    else format.alignment
                val style = bodyStyle.copy(
                    color = if (cell.result is CellValue.Error) palette.danger.toComposeColor() else foreground,
                    fontWeight = if (format.bold) FontWeight.SemiBold else FontWeight.Normal,
                )
                label(cell.formatted(), view.rect(at), style, align)
            }
            drawRect(accent, active.topLeft, active.size, style = Stroke(2.dp.toPx()))
            drawCircle(accent, 4.5.dp.toPx(), active.bottomRight)
        }
        drawRect(header, size = Size(size.width, view.header))
        drawRect(header, Offset(0f, view.header), Size(view.gutter, (size.height - view.header).coerceAtLeast(0f)))
        clipRect(view.gutter, 0f, size.width, view.header) {
            for (column in columns) {
                val left = view.left(column)
                val right = view.left(column + 1)
                val rect = Rect(left, 0f, right, view.header)
                if (column == selected.column) drawRect(accent.copy(alpha = 0.12f), rect.topLeft, rect.size)
                label(CellAddress.columnName(column), rect, headerStyle, CellAlignment.CENTER)
                drawLine(border, Offset(right, 0f), Offset(right, view.header), hairline)
            }
        }
        clipRect(0f, view.header, view.gutter, size.height) {
            for (row in rows) {
                val top = view.top(row)
                val bottom = view.top(row + 1)
                val rect = Rect(0f, top, view.gutter, bottom)
                if (row == selected.row) drawRect(accent.copy(alpha = 0.12f), rect.topLeft, rect.size)
                label((row + 1).toString(), rect, headerStyle, CellAlignment.CENTER)
                drawLine(border, Offset(0f, bottom), Offset(view.gutter, bottom), hairline)
            }
        }
        drawLine(border, Offset(0f, view.header), Offset(size.width, view.header), hairline)
        drawLine(border, Offset(view.gutter, 0f), Offset(view.gutter, size.height), hairline)
        resizing?.let {
            val x = view.left(it.column) + (it.width * view.scale).toFloat()
            drawLine(accent, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
        }
    }
}

private fun SheetDisplayCell.formatted(): String {
    val number = result as? CellValue.Number ?: return result?.display().orEmpty()
    return when (content.format.number) {
        CellNumberFormat.GENERAL -> number.display()
        CellNumberFormat.DECIMAL -> NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(number.number)
        CellNumberFormat.PERCENT -> NumberFormat.getPercentInstance().apply { maximumFractionDigits = 2 }.format(number.number)
    }
}
