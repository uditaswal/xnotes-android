package com.xnotes.core.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPageFinderTest {
    private fun inside(p: ScanPoint, quad: List<ScanPoint>): Boolean {
        var sign = 0
        for (i in quad.indices) {
            val a = quad[i]
            val b = quad[(i + 1) % quad.size]
            val cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    /** A [w] by [h] picture of a [page] quad of paper level [fg] on a [bg] table, with a little ink on the paper. */
    private fun scene(w: Int, h: Int, page: List<ScanPoint>, bg: Int = 40, fg: Int = 235): ScanImage {
        val image = ScanImage(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val on = inside(ScanPoint(x + 0.5, y + 0.5), page)
            // Ink: a grid of dark dots on the page, and a faint stripe of light on the table.
            val ink = on && x % 23 < 3 && y % 17 < 3
            val level = when {
                ink -> 60
                on -> fg
                (x + y) % 41 == 0 -> bg + 6
                else -> bg
            }
            image[x, y] = ScanImage.grey(level)
        }
        return image
    }

    private fun assertCorners(expected: List<ScanPoint>, found: ScanQuad, w: Int, h: Int) {
        val want = ScanQuad.ordered(expected).scaled(1.0 / w, 1.0 / h)
        for ((a, b) in want.corners.zip(found.corners)) {
            assertEquals("x of $a", a.x, b.x, 0.02)
            assertEquals("y of $a", a.y, b.y, 0.02)
        }
    }

    @Test fun findsATurnedWhitePageOnADarkTable() {
        val page = listOf(ScanPoint(150.0, 80.0), ScanPoint(640.0, 140.0), ScanPoint(600.0, 520.0), ScanPoint(110.0, 460.0))
        val found = ScanPageFinder.find(scene(800, 600, page))
        assertNotNull(found)
        assertCorners(page, found!!, 800, 600)
    }

    @Test fun findsThePageInABigPhotoByTheSameFractions() {
        val page = listOf(ScanPoint(300.0, 160.0), ScanPoint(1280.0, 280.0), ScanPoint(1200.0, 1040.0), ScanPoint(220.0, 920.0))
        val found = ScanPageFinder.find(scene(1600, 1200, page))
        assertNotNull(found)
        assertCorners(page, found!!, 1600, 1200)
    }

    @Test fun findsADarkFolderOnAPaleDesk() {
        val page = listOf(ScanPoint(120.0, 100.0), ScanPoint(560.0, 90.0), ScanPoint(600.0, 480.0), ScanPoint(100.0, 500.0))
        val found = ScanPageFinder.find(scene(720, 600, page, bg = 220, fg = 50))
        assertNotNull(found)
        assertCorners(page, found!!, 720, 600)
    }

    @Test fun returnsNothingForAPlainPicture() {
        val flat = ScanImage(400, 300, IntArray(400 * 300) { ScanImage.grey(128) })
        assertNull(ScanPageFinder.find(flat))
    }

    @Test fun ignoresASpeckThatIsTooSmallToBeAPage() {
        val speck = listOf(ScanPoint(10.0, 10.0), ScanPoint(60.0, 10.0), ScanPoint(60.0, 50.0), ScanPoint(10.0, 50.0))
        assertNull(ScanPageFinder.find(scene(800, 600, speck)))
    }

    @Test fun otsuSplitsTwoLevelsBetweenThem() {
        val values = IntArray(1000) { if (it % 2 == 0) 30 else 220 }
        val t = ScanPageFinder.otsu(values)
        assertTrue("threshold $t", t in 30 until 220)
    }

    @Test fun hullKeepsOnlyTheOuterPoints() {
        val points = listOf(ScanPoint(0.0, 0.0), ScanPoint(10.0, 0.0), ScanPoint(10.0, 10.0), ScanPoint(0.0, 10.0), ScanPoint(5.0, 5.0), ScanPoint(5.0, 0.0))
        assertEquals(4, ScanPageFinder.convexHull(points).size)
    }
}
