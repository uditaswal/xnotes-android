package com.xnotes.core.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPerspectiveTest {
    private val skewed = ScanQuad(ScanPoint(30.0, 20.0), ScanPoint(190.0, 40.0), ScanPoint(170.0, 150.0), ScanPoint(10.0, 130.0))
    private val rect = listOf(ScanPoint(0.0, 0.0), ScanPoint(300.0, 0.0), ScanPoint(300.0, 400.0), ScanPoint(0.0, 400.0))

    @Test fun theMapTakesEachCornerExactlyToItsPartner() {
        val map = Homography.between(rect, skewed.corners)
        for ((from, to) in rect.zip(skewed.corners)) {
            val p = map.map(from.x, from.y)
            assertEquals(to.x, p.x, 1e-6)
            assertEquals(to.y, p.y, 1e-6)
        }
    }

    @Test fun anIdentityPairLeavesPointsWhereTheyWere() {
        val map = Homography.between(rect, rect)
        val p = map.map(120.0, 77.0)
        assertEquals(120.0, p.x, 1e-6)
        assertEquals(77.0, p.y, 1e-6)
    }

    @Test fun threePointsOnALineAreRefused() {
        val line = listOf(ScanPoint(0.0, 0.0), ScanPoint(1.0, 0.0), ScanPoint(2.0, 0.0), ScanPoint(3.0, 1.0))
        val failed = runCatching { Homography.between(rect, line) }.isFailure
        assertTrue(failed)
    }

    @Test fun flatteningAnUprightRectangleCopiesThatRegion() {
        // Red grows with x and green with y, so each output pixel says where it came from.
        val src = ScanImage(100, 100)
        for (y in 0 until 100) for (x in 0 until 100) src[x, y] = ScanImage.pack(255, x * 2, y * 2, 0)
        val quad = ScanQuad(ScanPoint(10.0, 10.0), ScanPoint(90.0, 10.0), ScanPoint(90.0, 90.0), ScanPoint(10.0, 90.0))
        val out = ScanWarp.flatten(src, quad, 80)
        assertEquals(80, out.width)
        assertEquals(80, out.height)
        val first = out[0, 0]
        val last = out[79, 79]
        assertEquals(20.0, ((first shr 16) and 0xFF).toDouble(), 2.0)
        assertEquals(20.0, ((first shr 8) and 0xFF).toDouble(), 2.0)
        assertEquals(178.0, ((last shr 16) and 0xFF).toDouble(), 2.0)
        assertEquals(178.0, ((last shr 8) and 0xFF).toDouble(), 2.0)
    }

    @Test fun flatteningATurnedPageMakesItUpright() {
        // A white page turned 30 degrees on a black table comes out white to its very corners.
        val page = listOf(ScanPoint(120.0, 40.0), ScanPoint(330.0, 100.0), ScanPoint(270.0, 310.0), ScanPoint(60.0, 250.0))
        val src = ScanImage(400, 350)
        for (y in 0 until 350) for (x in 0 until 400) {
            var sign = 0
            var inside = true
            for (i in 0 until 4) {
                val a = page[i]
                val b = page[(i + 1) % 4]
                val cross = (b.x - a.x) * (y + 0.5 - a.y) - (b.y - a.y) * (x + 0.5 - a.x)
                val s = if (cross > 0) 1 else -1
                if (sign == 0) sign = s else if (s != sign) inside = false
            }
            src[x, y] = ScanImage.grey(if (inside) 255 else 0)
        }
        val out = ScanWarp.flatten(src, ScanQuad.ordered(page), 300)
        // Skip the outermost ring, where blending with the table is allowed.
        var dark = 0
        for (y in 3 until out.height - 3) for (x in 3 until out.width - 3) if ((out[x, y] and 0xFF) < 200) dark++
        assertEquals(0, dark)
    }

    @Test fun outputSizeKeepsTheShapeAndFitsTheLimit() {
        val quad = ScanQuad(ScanPoint(0.0, 0.0), ScanPoint(2000.0, 0.0), ScanPoint(2000.0, 3000.0), ScanPoint(0.0, 3000.0))
        val (w, h) = ScanWarp.outputSize(quad, 1500)
        assertEquals(1000, w)
        assertEquals(1500, h)
    }

    @Test fun quadHelpersAgreeWithTheShape() {
        assertTrue(skewed.isConvex())
        assertFalse(ScanQuad(ScanPoint(0.0, 0.0), ScanPoint(10.0, 10.0), ScanPoint(10.0, 0.0), ScanPoint(0.0, 10.0)).isConvex())
        val ordered = ScanQuad.ordered(listOf(skewed.bottomRight, skewed.topLeft, skewed.bottomLeft, skewed.topRight))
        assertEquals(skewed, ordered)
        assertEquals(skewed.area(), ScanQuad.ordered(skewed.corners.reversed()).area(), 1e-9)
    }
}
