package com.xnotes.core.shapes

import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RoughTest {

    private val ink = Rgba(0, 0, 0)

    private fun box(x: Double = 10.0, y: Double = 20.0) = ShapeItem(ShapeKind.RECTANGLE, Pt(x, y), Pt(x + 160.0, y + 90.0), ink)

    /** Every coordinate of [paths], control points included, as one list. */
    private fun coords(paths: List<ShapePath>): List<Double> = paths.flatMap { p ->
        p.contours.flatMap { c ->
            listOf(c.start.x, c.start.y) + c.segments.flatMap { s ->
                when (s) {
                    is VectorSeg.Line -> listOf(s.end.x, s.end.y)
                    is VectorSeg.Cubic -> listOf(s.c1.x, s.c1.y, s.c2.x, s.c2.y, s.end.x, s.end.y)
                }
            }
        }
    }

    @Test fun architectLeavesThePathsAlone() {
        val clean = box().paths()
        assertSame(clean, Rough.apply(clean, 0, 7, 3.0))
    }

    @Test fun theSameSeedDrawsTheSameWobbleEveryTime() {
        val clean = box().paths()
        assertEquals(coords(Rough.apply(clean, 1, 42, 3.0)), coords(Rough.apply(clean, 1, 42, 3.0)))
        assertEquals(coords(Rough.apply(clean, 2, 42, 3.0)), coords(Rough.apply(clean, 2, 42, 3.0)))
    }

    @Test fun aDifferentSeedWobblesDifferently() {
        val clean = box().paths()
        assertNotEquals(coords(Rough.apply(clean, 1, 1, 3.0)), coords(Rough.apply(clean, 1, 2, 3.0)))
    }

    @Test fun roughActuallyMovesThePath() {
        val clean = box().paths()
        assertNotEquals(coords(clean), coords(Rough.apply(clean, 1, 5, 3.0)))
    }

    @Test fun cartoonistStraysFurtherThanArtist() {
        val clean = coords(box().paths())
        // Averaged over several seeds, so one lucky draw cannot decide it.
        fun drift(level: Int) = (1..24).sumOf { seed ->
            coords(Rough.apply(box().paths(), level, seed, 3.0)).zip(clean).sumOf { (a, b) -> kotlin.math.abs(a - b) }
        }
        assertTrue(drift(2) > drift(1))
    }

    @Test fun movingAShapeKeepsItsWobble() {
        val a = Rough.apply(box(10.0, 20.0).paths(), 2, 77, 3.0)
        val b = Rough.apply(box(110.0, 220.0).paths(), 2, 77, 3.0)
        val ca = coords(a)
        val cb = coords(b)
        assertEquals(ca.size, cb.size)
        for (i in ca.indices) assertEquals(ca[i] + if (i % 2 == 0) 100.0 else 200.0, cb[i], 1e-6)
    }

    @Test fun headsStayClean() {
        val arrow = ShapeItem(ShapeKind.ARROW, Pt(0.0, 0.0), Pt(200.0, 0.0), ink)
        val clean = arrow.paths()
        val rough = Rough.apply(clean, 2, 3, 3.0)
        for (i in clean.indices) {
            if (clean[i].role == PathRole.HEAD || clean[i].role == PathRole.HEAD_FILLED) assertSame(clean[i], rough[i])
        }
    }

    @Test fun aClosedContourStaysClosedAndJoined() {
        val clean = box().paths().first { it.role == PathRole.OUTLINE }.contours.single()
        val c = Rough.apply(box().paths(), 2, 4, 3.0).first { it.role == PathRole.OUTLINE }.contours.single()
        assertTrue(c.closed)
        // A contour that ends on its start in the clean shape still does after the wobble; one that
        // closes implicitly is left to close the same way.
        if (clean.segments.last().end.distanceTo(clean.start) < 1e-9) assertEquals(c.start, c.segments.last().end)
    }

    @Test fun hatchStaysInsideTheBoxAndIsRepeatable() {
        val outline = box().paths().first { it.role == PathRole.OUTLINE }.contours
        val lines = Rough.hatch(outline, 9.0, -0.785, 0, 1, 3.0)
        assertTrue(lines.isNotEmpty())
        for (l in lines) for (p in listOf(l.start, l.segments.last().end)) {
            assertTrue(p.x >= 10.0 - 1e-6 && p.x <= 170.0 + 1e-6 && p.y >= 20.0 - 1e-6 && p.y <= 110.0 + 1e-6)
        }
        val again = Rough.hatch(outline, 9.0, -0.785, 0, 1, 3.0)
        assertEquals(lines.map { it.start }, again.map { it.start })
    }

    @Test fun anOpenContourIsNotHatched() {
        val open = VectorContour(Pt(0.0, 0.0), listOf(VectorSeg.Line(Pt(10.0, 10.0))), closed = false)
        assertTrue(Rough.hatch(listOf(open), 5.0, 0.5, 0, 1, 3.0).isEmpty())
    }

    @Test fun sloppinessLevelsRoundTrip() {
        for (s in Sloppiness.entries) assertEquals(s, Sloppiness.ofLevel(s.level))
        assertEquals(Sloppiness.ARCHITECT, Sloppiness.ofLevel(99))
    }
}
