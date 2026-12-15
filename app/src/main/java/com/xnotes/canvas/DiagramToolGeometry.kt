package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Glue
import com.xnotes.core.model.Routing
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.Head
import kotlin.math.abs
import kotlin.math.max

/** How a selection lines up: along an edge or a middle, or spread evenly between its two outermost members. */
enum class AlignHow { LEFT, CENTER, RIGHT, TOP, MIDDLE, BOTTOM, SPREAD_ACROSS, SPREAD_DOWN }

/** The four sides a connected copy can grow out of. */
enum class DiagramSide(val dx: Double, val dy: Double) {
    RIGHT(1.0, 0.0), BOTTOM(0.0, 1.0), LEFT(-1.0, 0.0), TOP(0.0, -1.0);

    val opposite: DiagramSide get() = when (this) { RIGHT -> LEFT; LEFT -> RIGHT; TOP -> BOTTOM; BOTTOM -> TOP }
}

/** Snapping, align/distribute and "grow a connected copy": plain geometry, no Android. */
object DiagramGeometry {

    /**
     * [p] pulled onto the middle lines of the other items' boxes (their centre x and centre y, and
     * their edge midpoints) when it is within [reach] of one: how a dragged corner lines up with
     * its neighbours without a modifier key. Each axis snaps on its own.
     */
    fun snap(p: Pt, others: List<Rect>, reach: Double): Pt {
        var x = p.x
        var y = p.y
        var bestX = reach
        var bestY = reach
        for (r in others) {
            for (cx in listOf(r.centerX, r.x, r.right)) {
                val d = abs(p.x - cx)
                if (d <= bestX) {
                    bestX = d
                    x = cx
                }
            }
            for (cy in listOf(r.centerY, r.y, r.bottom)) {
                val d = abs(p.y - cy)
                if (d <= bestY) {
                    bestY = d
                    y = cy
                }
            }
        }
        return Pt(x, y)
    }

    /**
     * How far each of [boxes] must move to line up as [how] says, in the same order. Spreading keeps
     * the two outermost where they are and gives the ones between them equal gaps; it needs three
     * boxes and moves none with fewer.
     */
    fun deltas(boxes: List<Rect>, how: AlignHow): List<Pt> {
        if (boxes.size < 2) return boxes.map { Pt.ZERO }
        val left = boxes.minOf { it.x }
        val right = boxes.maxOf { it.right }
        val top = boxes.minOf { it.y }
        val bottom = boxes.maxOf { it.bottom }
        return when (how) {
            AlignHow.LEFT -> boxes.map { Pt(left - it.x, 0.0) }
            AlignHow.RIGHT -> boxes.map { Pt(right - it.right, 0.0) }
            AlignHow.CENTER -> boxes.map { Pt((left + right) / 2.0 - it.centerX, 0.0) }
            AlignHow.TOP -> boxes.map { Pt(0.0, top - it.y) }
            AlignHow.BOTTOM -> boxes.map { Pt(0.0, bottom - it.bottom) }
            AlignHow.MIDDLE -> boxes.map { Pt(0.0, (top + bottom) / 2.0 - it.centerY) }
            AlignHow.SPREAD_ACROSS -> spread(boxes, horizontal = true)
            AlignHow.SPREAD_DOWN -> spread(boxes, horizontal = false)
        }
    }

    private fun spread(boxes: List<Rect>, horizontal: Boolean): List<Pt> {
        if (boxes.size < 3) return boxes.map { Pt.ZERO }
        val order = boxes.indices.sortedBy { if (horizontal) boxes[it].centerX else boxes[it].centerY }
        val first = boxes[order.first()]
        val last = boxes[order.last()]
        val span = if (horizontal) last.right - first.x else last.bottom - first.y
        val used = order.sumOf { if (horizontal) boxes[it].w else boxes[it].h }
        val gap = (span - used) / (boxes.size - 1)
        val out = MutableList(boxes.size) { Pt.ZERO }
        var at = if (horizontal) first.x else first.y
        for (i in order) {
            val b = boxes[i]
            out[i] = if (horizontal) Pt(at - b.x, 0.0) else Pt(0.0, at - b.y)
            at += (if (horizontal) b.w else b.h) + gap
        }
        return out
    }

    /** The index of [item]'s connection point that faces [side] most squarely, or -1 when it has none. */
    fun pointFacing(item: CanvasItem, side: DiagramSide): Int {
        val points = Glue.points(item)
        if (points.isEmpty()) return -1
        val c = item.bounds().center
        return points.indices.maxByOrNull { (points[it].at.x - c.x) * side.dx + (points[it].at.y - c.y) * side.dy } ?: -1
    }

    /**
     * A copy of [source] grown out of [side], with a connector glued from one to the other. [copy]
     * is a fresh deep copy of [source]; this moves it a box and a gap along [side] and returns the
     * connector, headed at the copy. The connector is the same width and colour as the source's outline.
     */
    fun connectedCopy(source: ShapeItem, copy: ShapeItem, side: DiagramSide, gap: Double): ConnectorItem {
        val b = source.bounds()
        // The box itself, not the bounds with the stroke around it, so the gap is the one asked for.
        val step = if (side.dx != 0.0) source.box.w + gap else source.box.h + gap
        copy.translate(side.dx * step, side.dy * step)
        val from = pointFacing(source, side)
        val to = pointFacing(copy, side.opposite)
        val a = Glue.point(source, from)?.at ?: b.center
        val z = Glue.point(copy, to)?.at ?: copy.bounds().center
        val routing = if (side.dx != 0.0 && abs(a.y - z.y) < 1e-6 || side.dy != 0.0 && abs(a.x - z.x) < 1e-6) Routing.STRAIGHT else Routing.ELBOW
        return ConnectorItem(
            routing, ConnectorEnd(a, source, from), ConnectorEnd(z, copy, to), source.strokeRgba, max(1.0, source.strokeWidth),
            headEnd = Head.OPEN,
        )
    }

    /** [end] put back on the point of its target it is glued to, as that target now stands; unchanged when loose. */
    fun reglue(end: ConnectorEnd): ConnectorEnd {
        val t = end.target ?: return end
        val p = Glue.point(t, end.point) ?: return end
        return ConnectorEnd(p.at, t, end.point)
    }
}
