package com.xnotes.core.shapes

import com.xnotes.core.geometry.Pt
import com.xnotes.core.vector.PathFlattener
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * How hand-drawn a diagram shape looks: the "sloppiness" of a sketching tool. Architect is the
 * clean outline; artist and cartoonist wobble it a little and a lot.
 */
enum class Sloppiness(val id: String, val level: Int) {
    ARCHITECT("architect", 0),
    ARTIST("artist", 1),
    CARTOONIST("cartoonist", 2);

    companion object {
        fun ofLevel(level: Int): Sloppiness = entries.firstOrNull { it.level == level } ?: ARCHITECT
    }
}

/**
 * The hand-drawn renderer: it takes a shape's clean paths and returns the same paths bent by a
 * small, repeatable wobble. The wobble depends only on the item's [seed] and on the order of its
 * points, never on where they are, so a shape keeps its look when it is moved, saved and reopened,
 * and two draws of the same shape are identical. Heads are left clean so they stay readable.
 */
object Rough {

    /** [paths] roughened to [level] (0 is untouched), seeded by [seed], for an outline [width] wide. */
    fun apply(paths: List<ShapePath>, level: Int, seed: Int, width: Double): List<ShapePath> {
        if (level <= 0) return paths
        return paths.mapIndexed { i, p ->
            if (p.role == PathRole.HEAD || p.role == PathRole.HEAD_FILLED) p
            else ShapePath(
                p.contours.mapIndexed { j, c -> contour(c, level, Rng(mix(seed, i * 131 + j)), width) },
                p.role,
                p.fillRule,
            )
        }
    }

    /** One contour bent: its points nudged, its straight runs bowed into shallow curves. */
    fun contour(c: VectorContour, level: Int, rng: Rng, width: Double): VectorContour {
        if (level <= 0 || c.segments.isEmpty()) return c
        val base = amplitude(level, width)
        val first = nudge(c.start, base, rng)
        var cur = first
        var raw = c.start
        val out = ArrayList<VectorSeg>(c.segments.size)
        for ((i, seg) in c.segments.withIndex()) {
            val last = i == c.segments.lastIndex
            val closesOnStart = c.closed && last && seg.end.distanceTo(c.start) < 1e-9
            when (seg) {
                is VectorSeg.Line -> {
                    val len = raw.distanceTo(seg.end)
                    val amp = min(base, len * MAX_SHARE)
                    val end = if (closesOnStart) first else nudge(seg.end, amp, rng)
                    val dir = end - cur
                    val n = if (dir.length() < 1e-9) Pt.ZERO else dir.normalized().perp()
                    val b1 = rng.signed() * amp * BOW
                    val b2 = rng.signed() * amp * BOW
                    out += VectorSeg.Cubic(cur + dir * (1.0 / 3.0) + n * b1, cur + dir * (2.0 / 3.0) + n * b2, end)
                    cur = end
                }
                is VectorSeg.Cubic -> {
                    val len = raw.distanceTo(seg.end)
                    val amp = min(base, max(len, 1.0) * MAX_SHARE)
                    val end = if (closesOnStart) first else nudge(seg.end, amp, rng)
                    out += VectorSeg.Cubic(nudge(seg.c1, amp, rng), nudge(seg.c2, amp, rng), end)
                    cur = end
                }
            }
            raw = seg.end
        }
        return VectorContour(first, out, c.closed)
    }

    /**
     * Hatch lines that fill the closed [contours]: parallel strokes [gap] apart at [angle] radians,
     * cut to the outline by the even-odd rule, as open stroke-only paths. With a [level] above zero
     * each stroke is nudged the same repeatable way. Empty when nothing is closed.
     */
    fun hatch(contours: List<VectorContour>, gap: Double, angle: Double, level: Int, seed: Int, width: Double): List<VectorContour> {
        val rings = contours.filter { it.closed }.map { PathFlattener.flatten(it, 0.5) }.filter { it.size >= 3 }
        if (rings.isEmpty() || gap <= 0.0) return emptyList()
        val dir = Pt(cos(angle), sin(angle))
        val nrm = dir.perp()
        // Work in (along, across) coordinates so the scan is a plain horizontal sweep.
        fun across(p: Pt) = p.x * nrm.x + p.y * nrm.y
        fun along(p: Pt) = p.x * dir.x + p.y * dir.y
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (r in rings) for (p in r) {
            lo = min(lo, across(p))
            hi = max(hi, across(p))
        }
        val rng = Rng(mix(seed, HATCH_SALT))
        val out = ArrayList<VectorContour>()
        var y = ceil(lo / gap) * gap
        if (y <= lo) y += gap
        while (y < hi) {
            val hits = ArrayList<Double>()
            for (r in rings) {
                for (i in r.indices) {
                    val a = r[i]
                    val b = r[(i + 1) % r.size]
                    val ya = across(a)
                    val yb = across(b)
                    if ((ya <= y && yb > y) || (yb <= y && ya > y)) {
                        val t = (y - ya) / (yb - ya)
                        hits += along(a) + (along(b) - along(a)) * t
                    }
                }
            }
            hits.sort()
            var k = 0
            while (k + 1 < hits.size) {
                val a = dir * hits[k] + nrm * y
                val b = dir * hits[k + 1] + nrm * y
                if (a.distanceTo(b) > 1.0) {
                    val line = VectorContour(a, listOf(VectorSeg.Line(b)), false)
                    out += if (level > 0) contour(line, level, rng, width) else line
                }
                k += 2
            }
            y += gap
        }
        return out
    }

    /** How far a point may stray, in content px, for [level] and an outline [width]. */
    fun amplitude(level: Int, width: Double): Double = when {
        level <= 0 -> 0.0
        level == 1 -> 1.1 + width * 0.12
        else -> 2.6 + width * 0.3
    }

    private fun nudge(p: Pt, amp: Double, rng: Rng): Pt = Pt(p.x + rng.signed() * amp, p.y + rng.signed() * amp)

    /** A segment never strays more than this share of its own length, so short edges stay recognisable. */
    private const val MAX_SHARE = 0.08
    private const val BOW = 1.4
    private const val HATCH_SALT = 0x4A7C15

    private fun mix(seed: Int, salt: Int): Long {
        var h = (seed.toLong() shl 32) xor (salt.toLong() and 0xffffffffL)
        h = h * -0x61c8864680b583ebL
        h = h xor (h ushr 29)
        return h
    }

    /** A tiny seeded generator (xorshift), so the wobble is the same on every device and run. */
    class Rng(seed: Long) {
        private var s: Long = if (seed == 0L) 0x2545F4914F6CDD1DL else seed

        private fun nextLong(): Long {
            s = s xor (s shl 13)
            s = s xor (s ushr 7)
            s = s xor (s shl 17)
            return s
        }

        /** A value in [0, 1). */
        fun next(): Double = ((nextLong() ushr 11).toDouble()) / (1L shl 53).toDouble()

        /** A value in [-1, 1). */
        fun signed(): Double = next() * 2.0 - 1.0
    }
}
