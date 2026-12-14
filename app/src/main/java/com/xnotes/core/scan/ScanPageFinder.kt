package com.xnotes.core.scan

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Finds the sheet of paper in a photo. The picture is shrunk to about 800 px, turned grey and
 * blurred; the paper is then the largest patch that is either brighter or darker than the table
 * under it (the split is Otsu's). The patch's convex hull is cut down to its four widest corners.
 * Of the bright and the dark reading, the one whose outline lies on stronger edges wins, so a dark
 * folder on a pale desk is found as well as a white page on a dark one.
 *
 * The answer is a [ScanQuad] in fractions of the picture, or null when nothing page-shaped is
 * there, in which case the caller offers the whole picture.
 */
object ScanPageFinder {
    private const val WORK_SIDE = 800
    private const val MIN_AREA = 0.15
    private const val MAX_AREA = 0.985
    private const val EDGE_LEVEL = 24.0

    fun find(image: ScanImage): ScanQuad? {
        val small = image.downscaled(WORK_SIDE)
        val w = small.width
        val h = small.height
        val grey = boxBlur(small.luma(), w, h, 2)
        val threshold = otsu(grey)
        val edges = gradient(grey, w, h)
        var best: ScanQuad? = null
        var bestScore = -1.0
        for (bright in booleanArrayOf(true, false)) {
            val mask = BooleanArray(w * h) { (grey[it] > threshold) == bright }
            val patch = largestPatch(mask, w, h) ?: continue
            val quad = quadOf(patch, w, h) ?: continue
            val share = quad.area() / (w.toDouble() * h)
            if (share < MIN_AREA || share > MAX_AREA || !quad.isConvex()) continue
            val score = edgeSupport(quad, edges, w, h)
            if (score > bestScore) { bestScore = score; best = quad }
        }
        val found = best ?: return null
        return ScanQuad.ordered(found.corners).scaled(1.0 / w, 1.0 / h)
    }

    /** Brightness smoothed with a (2 [radius] + 1) square window, edges clamped. */
    internal fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val tmp = IntArray(src.size)
        val out = IntArray(src.size)
        val span = 2 * radius + 1
        for (y in 0 until h) {
            var sum = 0
            for (k in -radius..radius) sum += src[y * w + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[y * w + x] = sum / span
                sum += src[y * w + (x + radius + 1).coerceAtMost(w - 1)] - src[y * w + (x - radius).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (k in -radius..radius) sum += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / span
                sum += tmp[(y + radius + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - radius).coerceAtLeast(0) * w + x]
            }
        }
        return out
    }

    /** The brightness that best splits dark from light (Otsu): the level that maximises the variance between the two groups. */
    internal fun otsu(grey: IntArray): Int {
        val histogram = IntArray(256)
        for (v in grey) histogram[v.coerceIn(0, 255)]++
        val total = grey.size.toDouble()
        var sumAll = 0.0
        for (i in 0 until 256) sumAll += i * histogram[i].toDouble()
        var below = 0.0
        var sumBelow = 0.0
        var best = 127
        var bestVariance = -1.0
        for (t in 0 until 256) {
            below += histogram[t]
            if (below == 0.0) continue
            val above = total - below
            if (above == 0.0) break
            sumBelow += t * histogram[t].toDouble()
            val meanBelow = sumBelow / below
            val meanAbove = (sumAll - sumBelow) / above
            val variance = below * above * (meanBelow - meanAbove) * (meanBelow - meanAbove)
            if (variance > bestVariance) { bestVariance = variance; best = t }
        }
        return best
    }

    /** Sobel edge strength per pixel, scaled so a clean step of 255 levels reads 255. */
    private fun gradient(grey: IntArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val gx = -grey[i - w - 1] + grey[i - w + 1] - 2 * grey[i - 1] + 2 * grey[i + 1] - grey[i + w - 1] + grey[i + w + 1]
            val gy = -grey[i - w - 1] - 2 * grey[i - w] - grey[i - w + 1] + grey[i + w - 1] + 2 * grey[i + w] + grey[i + w + 1]
            out[i] = (hypot(gx.toDouble(), gy.toDouble()) / 4.0).toFloat()
        }
        return out
    }

    /** The share of points along the quad's outline that sit on (or next to) a strong edge. */
    private fun edgeSupport(quad: ScanQuad, edges: FloatArray, w: Int, h: Int): Double {
        var hits = 0
        var count = 0
        val c = quad.corners
        for (side in 0 until 4) {
            val a = c[side]
            val b = c[(side + 1) % 4]
            for (step in 0 until 48) {
                val t = (step + 0.5) / 48.0
                val px = (a.x + (b.x - a.x) * t).toInt()
                val py = (a.y + (b.y - a.y) * t).toInt()
                var strongest = 0f
                for (dy in -3..3) for (dx in -3..3) {
                    val x = px + dx
                    val y = py + dy
                    if (x in 0 until w && y in 0 until h) strongest = max(strongest, edges[y * w + x])
                }
                // A side lying on the picture's own border has no edge to show; count it as supported.
                val onBorder = px <= 3 || py <= 3 || px >= w - 4 || py >= h - 4
                if (strongest > EDGE_LEVEL || onBorder) hits++
                count++
            }
        }
        return hits.toDouble() / count
    }

    /** The pixels of the biggest 4-connected patch of [mask], or null when the mask is empty. */
    private fun largestPatch(mask: BooleanArray, w: Int, h: Int): IntArray? {
        val seen = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var best: IntArray? = null
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                if (x > 0 && mask[i - 1] && !seen[i - 1]) { seen[i - 1] = true; queue[tail++] = i - 1 }
                if (x < w - 1 && mask[i + 1] && !seen[i + 1]) { seen[i + 1] = true; queue[tail++] = i + 1 }
                if (i >= w && mask[i - w] && !seen[i - w]) { seen[i - w] = true; queue[tail++] = i - w }
                if (i < mask.size - w && mask[i + w] && !seen[i + w]) { seen[i + w] = true; queue[tail++] = i + w }
            }
            if (best == null || tail > best.size) best = queue.copyOf(tail)
        }
        return best
    }

    /** The four-corner shape that best covers [patch]: its convex hull cut down to the four corners enclosing the most area. */
    private fun quadOf(patch: IntArray, w: Int, h: Int): ScanQuad? {
        // A hull vertex is always the leftmost or rightmost pixel of its row, so only those are needed.
        val left = IntArray(h) { Int.MAX_VALUE }
        val right = IntArray(h) { -1 }
        for (i in patch) {
            val y = i / w
            val x = i % w
            if (x < left[y]) left[y] = x
            if (x > right[y]) right[y] = x
        }
        val points = ArrayList<ScanPoint>()
        for (y in 0 until h) if (right[y] >= 0) {
            points.add(ScanPoint(left[y].toDouble(), y.toDouble()))
            if (right[y] != left[y]) points.add(ScanPoint(right[y].toDouble(), y.toDouble()))
        }
        val hull = convexHull(points)
        if (hull.size < 4) return null
        var reduced = hull
        var epsilon = 1.0
        while (reduced.size > 24) {
            epsilon *= 1.5
            reduced = simplify(hull, epsilon)
            if (reduced.size < 4) return null
        }
        return widestQuad(reduced)
    }

    /** Convex hull by Andrew's monotone chain, in order, without repeating the first point. */
    internal fun convexHull(input: List<ScanPoint>): List<ScanPoint> {
        val sorted = input.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        if (sorted.size < 3) return sorted
        fun cross(o: ScanPoint, a: ScanPoint, b: ScanPoint) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val hull = ArrayList<ScanPoint>()
        for (p in sorted) {
            while (hull.size >= 2 && cross(hull[hull.size - 2], hull[hull.size - 1], p) <= 0) hull.removeAt(hull.size - 1)
            hull.add(p)
        }
        val lower = hull.size + 1
        for (p in sorted.asReversed().drop(1)) {
            while (hull.size >= lower && cross(hull[hull.size - 2], hull[hull.size - 1], p) <= 0) hull.removeAt(hull.size - 1)
            hull.add(p)
        }
        hull.removeAt(hull.size - 1)
        return hull
    }

    /** Douglas-Peucker on a closed polygon: fewer vertices that stay within [epsilon] of the outline. */
    private fun simplify(ring: List<ScanPoint>, epsilon: Double): List<ScanPoint> {
        // Split the ring at its first point and the point farthest from it, then simplify each half.
        val far = ring.indices.maxByOrNull { ScanQuad.dist(ring[0], ring[it]) } ?: return ring
        val first = ring.subList(0, far + 1)
        val second = ring.subList(far, ring.size) + ring[0]
        return douglasPeucker(first, epsilon).dropLast(1) + douglasPeucker(second, epsilon).dropLast(1)
    }

    private fun douglasPeucker(line: List<ScanPoint>, epsilon: Double): List<ScanPoint> {
        if (line.size < 3) return line
        val a = line.first()
        val b = line.last()
        var index = -1
        var farthest = 0.0
        for (i in 1 until line.size - 1) {
            val d = distanceToSegment(line[i], a, b)
            if (d > farthest) { farthest = d; index = i }
        }
        if (farthest <= epsilon || index < 0) return listOf(a, b)
        return douglasPeucker(line.subList(0, index + 1), epsilon).dropLast(1) + douglasPeucker(line.subList(index, line.size), epsilon)
    }

    private fun distanceToSegment(p: ScanPoint, a: ScanPoint, b: ScanPoint): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 == 0.0) return ScanQuad.dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    /** Of the vertices of a convex polygon, the four that enclose the most area. */
    internal fun widestQuad(ring: List<ScanPoint>): ScanQuad? {
        val n = ring.size
        if (n < 4) return null
        var best = 0.0
        var pick: IntArray? = null
        for (i in 0 until n - 3) for (j in i + 1 until n - 2) for (k in j + 1 until n - 1) for (l in k + 1 until n) {
            val area = abs(ScanQuad.shoelace(listOf(ring[i], ring[j], ring[k], ring[l])))
            if (area > best) { best = area; pick = intArrayOf(i, j, k, l) }
        }
        val p = pick ?: return null
        return ScanQuad.ordered(p.map { ring[it] })
    }
}
