package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.floor

/** Positions fixed-size flags at their anchors, spacing them apart within the visible edge. */
internal object StickyLayout {
    data class Slots(val tops: List<Double>, val overflowTop: Double?)

    /** Anchors must be sorted from top to bottom. One slot becomes a list when the edge is full. */
    fun pack(anchors: List<Double>, top: Double, bottom: Double, height: Double, gap: Double): Slots {
        if (anchors.isEmpty() || bottom - top < height) return Slots(emptyList(), null)
        val step = height + gap
        val capacity = floor((bottom - top + gap) / step).toInt()
        val overflow = anchors.size > capacity
        val count = minOf(anchors.size, capacity)
        val tops = ArrayList<Double>(count)
        for (i in 0 until count) {
            val minimum = if (i == 0) top else tops[i - 1] + step
            val maximum = bottom - height - (count - 1 - i) * step
            val ideal = if (overflow && i == count - 1) maximum else anchors[i] - height / 2
            tops.add(ideal.coerceIn(minimum.coerceAtMost(maximum), maximum))
        }
        val overflowTop = if (overflow) tops.removeAt(tops.lastIndex) else null
        return Slots(tops, overflowTop)
    }

    fun clamp(point: Pt, bounds: Rect) = Pt(
        point.x.coerceIn(bounds.left, bounds.right),
        point.y.coerceIn(bounds.top, bounds.bottom),
    )
}
