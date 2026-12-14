package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.xnotes.R
import com.xnotes.canvas.DiagramFill
import com.xnotes.canvas.DiagramHead
import com.xnotes.canvas.DiagramPick
import com.xnotes.canvas.DiagramStyle
import com.xnotes.core.model.Rgba
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.shapes.Sloppiness
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * The Diagram tool's one-row bar: the pointer (select, shapes, lines and arrows, text, sticky,
 * frame) and then the style chips (outline colour, fill, width, sloppiness, arrowheads). It floats
 * under the tool's button for as long as the tool is armed, without taking focus, so the page
 * under it keeps drawing. Each style chip cycles through its choices on a tap, keeping the row to
 * one line; the outline colour is the toolbar's active ink.
 */
@Composable
fun DiagramBar(editor: Editor) {
    val style = editor.diagram
    val palette = LocalPalette.current
    val maxWidth = LocalConfiguration.current.screenWidthDp.dp - BAR_MARGIN * 2
    Popup(popupPositionProvider = remember { BarBelowAnchor() }, properties = PopupProperties(focusable = false)) {
        Row(
            Modifier
                .testTag("diagram-bar")
                .widthIn(max = maxWidth)
                .floatingBar()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (chip in picks()) {
                PickChipBody(chip, style.pick == chip.pick, editor, style)
            }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(width = 1.dp, height = 22.dp).background(palette.border.toComposeColor()))
            Spacer(Modifier.width(4.dp))
            StyleChips(editor, style)
        }
    }
}

/** One pointer chip: its icon, lit while it is the pick. */
@Composable
private fun PickChipBody(chip: PickChip, selected: Boolean, editor: Editor, style: DiagramStyle) {
    val label = stringResource(chip.label)
    BarChip(label, selected, tag = "diagram-pick-${chip.pick.id}", onClick = { editor.updateDiagram(style.copy(pick = chip.pick)) }) { tint ->
        Icon(chip.icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** The style chips, after the pointer's. */
@Composable
private fun StyleChips(editor: Editor, style: DiagramStyle) {
    val palette = LocalPalette.current
    val ink = editor.toolbarColors.getOrNull(editor.activeColorIndex) ?: Rgba(0, 0, 0)
    var picking by remember { mutableStateOf(false) }
    val closed = style.pick == DiagramPick.RECTANGLE || style.pick == DiagramPick.ELLIPSE || style.pick == DiagramPick.DIAMOND
    val headed = style.pick == DiagramPick.ARROW || style.pick == DiagramPick.ELBOW_ARROW

    Box {
        BarChip(stringResource(R.string.diagram_stroke_colour), false, tag = "diagram-stroke", onClick = { picking = true }) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(ink.toComposeColor())
                    .border(1.5.dp, palette.border.toComposeColor(), CircleShape),
            )
        }
        if (picking) ColorSwitcherPopup(editor, editor.activeColorIndex) { picking = false }
    }

    val fillLabel = stringResource(
        when (style.fill) {
            DiagramFill.NONE -> R.string.diagram_fill_none
            DiagramFill.HATCH -> R.string.diagram_fill_hatch
            DiagramFill.SOLID -> R.string.diagram_fill_solid
        },
    )
    BarChip(fillLabel, false, tag = "diagram-fill", enabled = closed, onClick = { editor.updateDiagram(style.copy(fill = style.fill.next())) }) { tint ->
        FillGlyph(style.fill, tint)
    }

    val widthLabel = stringResource(R.string.diagram_width, style.width.toInt())
    BarChip(widthLabel, false, tag = "diagram-width", onClick = { editor.updateDiagram(style.copy(width = nextWidth(style.width))) }) { tint ->
        WidthGlyph(style.width, tint)
    }

    val sloppyLabel = stringResource(
        when (style.sloppiness) {
            Sloppiness.ARCHITECT -> R.string.diagram_sloppy_architect
            Sloppiness.ARTIST -> R.string.diagram_sloppy_artist
            Sloppiness.CARTOONIST -> R.string.diagram_sloppy_cartoonist
        },
    )
    BarChip(sloppyLabel, false, tag = "diagram-sloppy", onClick = { editor.updateDiagram(style.copy(sloppiness = style.sloppiness.next())) }) { tint ->
        SloppyGlyph(style.sloppiness, tint)
    }

    val headLabel = stringResource(
        when (style.headEnd) {
            DiagramHead.NONE -> R.string.diagram_head_none
            DiagramHead.ARROW -> R.string.diagram_head_arrow
            DiagramHead.TRIANGLE -> R.string.diagram_head_triangle
            DiagramHead.DOT -> R.string.diagram_head_dot
            DiagramHead.BAR -> R.string.diagram_head_bar
        },
    )
    BarChip(headLabel, false, tag = "diagram-head", enabled = headed, onClick = { editor.updateDiagram(style.copy(headEnd = style.headEnd.next())) }) { tint ->
        Icon(com.xnotes.ui.ShapeIcons.head(style.headEnd.head, atStart = false), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** A chip: a 38 dp rounded target that lights when [selected] and says [label] to a screen reader. */
@Composable
private fun BarChip(
    label: String,
    selected: Boolean,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable (tint: Color) -> Unit = {},
) {
    val palette = LocalPalette.current
    val tint = (if (selected) palette.selectionForeground else palette.text).toComposeColor().let { if (enabled) it else it.copy(alpha = 0.35f) }
    Box(
        Modifier
            .padding(horizontal = 1.dp)
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) palette.selectionBackground.toComposeColor() else Color.Transparent)
            .testTag(tag)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                this.selected = selected
            }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content(tint) }
}

private class PickChip(val pick: DiagramPick, val icon: ImageVector, @StringRes val label: Int)

private fun picks(): List<PickChip> = listOf(
    PickChip(DiagramPick.SELECT, XnotesIcons.select, R.string.diagram_select),
    PickChip(DiagramPick.RECTANGLE, ShapeIcons.of(ShapeKind.RECTANGLE), R.string.diagram_rectangle),
    PickChip(DiagramPick.ELLIPSE, ShapeIcons.of(ShapeKind.ELLIPSE), R.string.diagram_ellipse),
    PickChip(DiagramPick.DIAMOND, ShapeIcons.of(ShapeKind.DIAMOND), R.string.diagram_diamond),
    PickChip(DiagramPick.LINE, ShapeIcons.of(ShapeKind.LINE), R.string.diagram_line),
    PickChip(DiagramPick.ARROW, ShapeIcons.of(ShapeKind.ARROW), R.string.diagram_arrow),
    PickChip(DiagramPick.ELBOW_ARROW, XnotesIcons.elbowArrow, R.string.diagram_elbow_arrow),
    PickChip(DiagramPick.TEXT, XnotesIcons.textBox, R.string.diagram_text),
    PickChip(DiagramPick.STICKY, XnotesIcons.note, R.string.diagram_sticky),
    PickChip(DiagramPick.FRAME, XnotesIcons.fit, R.string.diagram_frame),
)

private fun DiagramFill.next(): DiagramFill = DiagramFill.entries[(ordinal + 1) % DiagramFill.entries.size]
private fun Sloppiness.next(): Sloppiness = Sloppiness.entries[(ordinal + 1) % Sloppiness.entries.size]
private fun DiagramHead.next(): DiagramHead = DiagramHead.entries[(ordinal + 1) % DiagramHead.entries.size]

private fun nextWidth(w: Double): Double = WIDTHS.firstOrNull { it > w + 0.01 } ?: WIDTHS.first()

private val WIDTHS = listOf(2.0, 3.0, 5.0)
private val BAR_MARGIN = 8.dp

/** A small square showing how a closed shape is filled. */
@Composable
private fun FillGlyph(fill: DiagramFill, tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val inset = 2.dp.toPx()
        val w = size.width - inset * 2
        val h = size.height - inset * 2
        val stroke = Stroke(1.6.dp.toPx())
        drawRoundRect(tint, Offset(inset, inset), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = stroke)
        when (fill) {
            DiagramFill.NONE -> Unit
            DiagramFill.SOLID -> drawRoundRect(tint.copy(alpha = 0.55f), Offset(inset, inset), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            DiagramFill.HATCH -> for (k in 1..3) {
                val f = k / 4f
                drawLine(tint, Offset(inset, inset + h * f), Offset(inset + w * f, inset), strokeWidth = 1.dp.toPx())
                drawLine(tint, Offset(inset + w * f, inset + h), Offset(inset + w, inset + h * f), strokeWidth = 1.dp.toPx())
            }
        }
    }
}

/** A short line as thick as the width it stands for. */
@Composable
private fun WidthGlyph(width: Double, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        drawLine(
            tint, Offset(3.dp.toPx(), size.height / 2), Offset(size.width - 3.dp.toPx(), size.height / 2),
            strokeWidth = (width.toFloat() * 0.8f).dp.toPx(), cap = StrokeCap.Round,
        )
    }
}

/** A line as steady or as shaky as the sloppiness it stands for. */
@Composable
private fun SloppyGlyph(level: Sloppiness, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val amp = when (level) {
            Sloppiness.ARCHITECT -> 0f
            Sloppiness.ARTIST -> 1.6.dp.toPx()
            Sloppiness.CARTOONIST -> 3.2.dp.toPx()
        }
        val y = size.height / 2
        val path = Path().apply {
            moveTo(2.dp.toPx(), y)
            val offsets = floatArrayOf(-1f, 1f, -1f, 1f)
            val dx = (size.width - 4.dp.toPx()) / offsets.size
            for (i in offsets.indices) {
                val x1 = 2.dp.toPx() + dx * (i + 1)
                quadraticBezierTo(x1 - dx / 2, y + offsets[i] * amp, x1, y)
            }
        }
        drawPath(path, tint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Puts the bar just under its anchor (above it when that would run off the screen), centred across the window. */
private class BarBelowAnchor : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val gap = 10
        val x = ((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0)
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height) below else (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}
