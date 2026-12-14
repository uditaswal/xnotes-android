package com.xnotes.core.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanFiltersTest {
    /** A page lit from the left (darker) to the right (brighter) with a black line of ink across the middle. */
    private fun unevenPage(): ScanImage {
        val w = 300
        val h = 200
        val image = ScanImage(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val light = 110 + 130 * x / w
            val ink = y in 98..101 && x in 40..260
            image[x, y] = ScanImage.grey(if (ink) light / 4 else light)
        }
        return image
    }

    @Test fun documentFilterMakesPaperWhiteAndInkBlackDespiteUnevenLight() {
        val out = ScanFilters.document(unevenPage())
        assertEquals(0xFF000000.toInt(), out[150, 99])
        assertEquals(0xFF000000.toInt(), out[60, 100])
        // Far from the ink, at both the dim and the bright end, the paper is white.
        assertEquals(0xFFFFFFFF.toInt(), out[10, 20])
        assertEquals(0xFFFFFFFF.toInt(), out[290, 20])
        assertEquals(0xFFFFFFFF.toInt(), out[150, 180])
    }

    @Test fun greyscaleHasEqualChannelsAndStretchesThePaperToWhite() {
        val tint = ScanImage(50, 50, IntArray(2500) { ScanImage.pack(255, 200, 190, 170) })
        tint[3, 3] = ScanImage.pack(255, 20, 20, 20)
        val out = ScanFilters.greyscale(tint)
        val p = out[25, 25]
        assertEquals((p shr 16) and 0xFF, p and 0xFF)
        assertTrue("paper ${p and 0xFF}", (p and 0xFF) >= 250)
    }

    @Test fun colourFilterPullsATintedPaperToWhiteButKeepsColourInk() {
        val page = ScanImage(60, 60, IntArray(3600) { ScanImage.pack(255, 220, 205, 180) })
        for (y in 10 until 14) for (x in 10 until 50) page[x, y] = ScanImage.pack(255, 200, 30, 30)
        val out = ScanFilters.colour(page)
        val paper = out[5, 40]
        assertTrue((paper shr 16) and 0xFF >= 250 && (paper shr 8) and 0xFF >= 250 && paper and 0xFF >= 250)
        val ink = out[30, 11]
        assertTrue(((ink shr 16) and 0xFF) > ((ink shr 8) and 0xFF) + 60)
    }

    @Test fun originalLeavesThePictureAlone() {
        val page = unevenPage()
        assertEquals(page, ScanFilters.apply(page, ScanFilter.ORIGINAL))
    }

    @Test fun rotatingFourQuarterTurnsGivesTheOriginalBack() {
        val page = ScanImage(3, 2, intArrayOf(1, 2, 3, 4, 5, 6))
        val once = page.rotated(1)
        assertEquals(2, once.width)
        assertEquals(3, once.height)
        // Clockwise: the old left column, read bottom to top, becomes the new top row.
        assertEquals(listOf(4, 1, 5, 2, 6, 3), once.argb.toList())
        assertEquals(page.argb.toList(), page.rotated(4).argb.toList())
        assertEquals(page.argb.toList(), once.rotated(1).rotated(1).rotated(1).argb.toList())
        assertEquals(page.rotated(3).argb.toList(), page.rotated(-1).argb.toList())
    }

    @Test fun downscalingKeepsTheShapeAndAveragesBlocks() {
        val page = ScanImage(8, 4, IntArray(32) { ScanImage.grey(if ((it % 8) < 4) 0 else 200) })
        val small = page.downscaled(4)
        assertEquals(4, small.width)
        assertEquals(2, small.height)
        assertEquals(0, small[0, 0] and 0xFF)
        assertEquals(200, small[3, 1] and 0xFF)
    }
}
