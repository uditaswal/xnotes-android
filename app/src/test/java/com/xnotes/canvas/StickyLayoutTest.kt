package com.xnotes.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickyLayoutTest {
    @Test fun aLoneFlagCentresOnItsAnchor() {
        val slots = StickyLayout.pack(listOf(300.0), 0.0, 1000.0, 44.0, 4.0)
        assertEquals(listOf(278.0), slots.tops)
        assertNull(slots.overflowTop)
    }

    @Test fun flagsAtTheSameHeightStackWithoutOverlap() {
        val slots = StickyLayout.pack(listOf(300.0, 300.0, 310.0), 0.0, 1000.0, 44.0, 4.0)
        assertEquals(3, slots.tops.size)
        for (i in 1 until slots.tops.size) assertTrue(slots.tops[i] - slots.tops[i - 1] >= 48.0 - 1e-9)
        assertNull(slots.overflowTop)
    }

    @Test fun flagsStayInsideTheVisibleEdge() {
        val slots = StickyLayout.pack(listOf(-50.0, 2000.0), 100.0, 400.0, 44.0, 4.0)
        assertEquals(100.0, slots.tops.first(), 1e-9)
        assertEquals(400.0 - 44.0, slots.tops.last(), 1e-9)
    }

    @Test fun aFullEdgeBecomesAListSlot() {
        val slots = StickyLayout.pack(List(10) { it * 5.0 }, 0.0, 150.0, 44.0, 4.0)
        assertNotNull(slots.overflowTop)
        assertTrue(slots.tops.size < 10)
        assertTrue(slots.overflowTop!! + 44.0 <= 150.0 + 1e-9)
    }
}
