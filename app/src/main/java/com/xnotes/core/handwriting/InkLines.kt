package com.xnotes.core.handwriting

/**
 * One pen point handed to a recogniser: position in canvas px and time in ms.
 */
data class InkPoint(val x: Double, val y: Double, val t: Long)

/** One stroke as plain points, with its bounding box precomputed for grouping. */
class InkStroke(val points: List<InkPoint>) {
    val top = points.minOf { it.y }
    val bottom = points.maxOf { it.y }
    val left = points.minOf { it.x }
    val height get() = bottom - top
    val centerY get() = (top + bottom) / 2
}

/**
 * Splits a handwriting selection into text lines, so a recogniser sees one line at a time.
 *
 * Recognisers read a line left to right; a page of strokes fed whole comes back garbled. Strokes
 * are put on the same line when their vertical extents overlap enough with the line built so far,
 * then lines are ordered top to bottom and the strokes inside each line left to right.
 */
object InkLines {
    /** A stroke joins a line when it overlaps at least this share of the shorter extent. */
    private const val OVERLAP = 0.4

    fun group(strokes: List<InkStroke>): List<List<InkStroke>> {
        val lines = ArrayList<MutableList<InkStroke>>()
        val tops = ArrayList<Double>()
        val bottoms = ArrayList<Double>()
        for (s in strokes.sortedBy { it.centerY }) {
            var placed = false
            for (i in lines.indices) {
                val overlap = minOf(bottoms[i], s.bottom) - maxOf(tops[i], s.top)
                val shorter = minOf(bottoms[i] - tops[i], s.height).coerceAtLeast(1.0)
                if (overlap >= OVERLAP * shorter) {
                    lines[i].add(s)
                    tops[i] = minOf(tops[i], s.top)
                    bottoms[i] = maxOf(bottoms[i], s.bottom)
                    placed = true
                    break
                }
            }
            if (!placed) {
                lines.add(mutableListOf(s))
                tops.add(s.top)
                bottoms.add(s.bottom)
            }
        }
        val order = lines.indices.sortedBy { tops[it] }
        return order.map { i -> lines[i].sortedBy { it.left } }
    }
}
