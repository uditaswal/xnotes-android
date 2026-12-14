package com.xnotes.core.scan

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** A point in a picture, in pixels or, for a [ScanQuad] held as fractions, in 0..1 of the picture. */
data class ScanPoint(val x: Double, val y: Double)

/**
 * The four corners of a sheet of paper in a picture, clockwise from the top-left one. The corners
 * are kept as fractions of the picture's width and height until they are scaled to pixels, so the
 * same quad serves a small preview and the full-size photo.
 */
data class ScanQuad(val topLeft: ScanPoint, val topRight: ScanPoint, val bottomRight: ScanPoint, val bottomLeft: ScanPoint) {
    val corners: List<ScanPoint> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun scaled(width: Double, height: Double) = ScanQuad(
        ScanPoint(topLeft.x * width, topLeft.y * height), ScanPoint(topRight.x * width, topRight.y * height),
        ScanPoint(bottomRight.x * width, bottomRight.y * height), ScanPoint(bottomLeft.x * width, bottomLeft.y * height),
    )

    /** This quad with the corner at [index] (0 top-left, 1 top-right, 2 bottom-right, 3 bottom-left) moved to [to]. */
    fun withCorner(index: Int, to: ScanPoint): ScanQuad {
        val c = corners.toMutableList()
        c[index] = to
        return ScanQuad(c[0], c[1], c[2], c[3])
    }

    fun area(): Double = abs(shoelace(corners)) / 2.0

    /** True when the corners turn the same way all round and do not cross: the shape a warp needs. */
    fun isConvex(): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            val c = corners[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-9) return false
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    /** The picture's own width: the mean of the top and bottom edges. */
    fun width(): Double = (dist(topLeft, topRight) + dist(bottomLeft, bottomRight)) / 2.0

    /** The picture's own height: the mean of the left and right edges. */
    fun height(): Double = (dist(topLeft, bottomLeft) + dist(topRight, bottomRight)) / 2.0

    companion object {
        /** The whole picture, pulled in by [margin] of its size on every side. */
        fun full(margin: Double = 0.0) = ScanQuad(
            ScanPoint(margin, margin), ScanPoint(1 - margin, margin), ScanPoint(1 - margin, 1 - margin), ScanPoint(margin, 1 - margin),
        )

        /** Four loose points put in clockwise order starting from the top-left one. */
        fun ordered(points: List<ScanPoint>): ScanQuad {
            require(points.size == 4) { "A quad has four corners" }
            val cx = points.sumOf { it.x } / 4.0
            val cy = points.sumOf { it.y } / 4.0
            // With y pointing down, a rising angle runs clockwise on the screen.
            val clockwise = points.sortedBy { atan2(it.y - cy, it.x - cx) }
            val start = clockwise.indices.minByOrNull { clockwise[it].x + clockwise[it].y } ?: 0
            val r = List(4) { clockwise[(start + it) % 4] }
            return ScanQuad(r[0], r[1], r[2], r[3])
        }

        fun dist(a: ScanPoint, b: ScanPoint) = hypot(a.x - b.x, a.y - b.y)

        internal fun shoelace(p: List<ScanPoint>): Double {
            var sum = 0.0
            for (i in p.indices) {
                val a = p[i]
                val b = p[(i + 1) % p.size]
                sum += a.x * b.y - b.x * a.y
            }
            return sum
        }
    }
}
