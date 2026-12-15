package com.xnotes.core.scan

import kotlin.math.abs
import kotlin.math.roundToInt

/** A projective map of the plane, the 3 by 3 matrix (row by row) that straightens a photographed page. */
class Homography(private val m: DoubleArray) {
    init { require(m.size == 9) }

    fun map(x: Double, y: Double): ScanPoint {
        val w = m[6] * x + m[7] * y + m[8]
        return ScanPoint((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w)
    }

    companion object {
        /**
         * The map that takes each of the four [from] points exactly to the one at the same place in
         * [to]. Throws when the points are degenerate (three on a line), which a convex quad is not.
         */
        fun between(from: List<ScanPoint>, to: List<ScanPoint>): Homography {
            require(from.size == 4 && to.size == 4) { "Four points each" }
            require(!threeOnALine(from) && !threeOnALine(to)) { "Degenerate corners" }
            // Eight unknowns (the ninth entry is 1): two equations per point pair.
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val (x, y) = from[i]
                val (u, v) = to[i]
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            for (col in 0 until 8) {
                var pivot = col
                for (r in col + 1 until 8) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
                require(abs(a[pivot][col]) > 1e-12) { "Degenerate corners" }
                val swap = a[col]; a[col] = a[pivot]; a[pivot] = swap
                for (r in 0 until 8) {
                    if (r == col) continue
                    val f = a[r][col] / a[col][col]
                    if (f != 0.0) for (c in col until 9) a[r][c] -= f * a[col][c]
                }
            }
            val h = DoubleArray(9)
            for (i in 0 until 8) h[i] = a[i][8] / a[i][i]
            h[8] = 1.0
            return Homography(h)
        }

        /** True when any three of [p] lie on one line, which no perspective map can carry to a quad. */
        private fun threeOnALine(p: List<ScanPoint>): Boolean {
            val scale = p.maxOf { maxOf(abs(it.x), abs(it.y)) }.coerceAtLeast(1.0)
            for (i in 0 until 4) for (j in i + 1 until 4) for (k in j + 1 until 4) {
                val cross = (p[j].x - p[i].x) * (p[k].y - p[i].y) - (p[j].y - p[i].y) * (p[k].x - p[i].x)
                if (abs(cross) < 1e-9 * scale * scale) return true
            }
            return false
        }
    }
}

/** Straightens a photographed page into a flat, upright picture. */
object ScanWarp {
    /** The size of the flat page for [quad] (in pixels of the photo): its own width and height, shrunk to fit [maxSide]. */
    fun outputSize(quad: ScanQuad, maxSide: Int): Pair<Int, Int> {
        var w = quad.width().coerceAtLeast(1.0)
        var h = quad.height().coerceAtLeast(1.0)
        val longer = maxOf(w, h)
        if (longer > maxSide) { w *= maxSide / longer; h *= maxSide / longer }
        return w.roundToInt().coerceAtLeast(1) to h.roundToInt().coerceAtLeast(1)
    }

    /**
     * The page inside [quad] (corners in pixels of [src]) as a flat picture no longer than
     * [maxSide] on either side. Each output pixel is traced back into the photo and blended
     * bilinearly, so the four corners land exactly on the output's corners.
     */
    fun flatten(src: ScanImage, quad: ScanQuad, maxSide: Int): ScanImage {
        val (w, h) = outputSize(quad, maxSide)
        val back = Homography.between(
            listOf(ScanPoint(0.0, 0.0), ScanPoint(w.toDouble(), 0.0), ScanPoint(w.toDouble(), h.toDouble()), ScanPoint(0.0, h.toDouble())),
            quad.corners,
        )
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            // Pixel centres, so the picture is not shifted by half a pixel.
            val p = back.map(x + 0.5, y + 0.5)
            out[y * w + x] = src.sample(p.x - 0.5, p.y - 0.5)
        }
        return ScanImage(w, h, out)
    }
}
