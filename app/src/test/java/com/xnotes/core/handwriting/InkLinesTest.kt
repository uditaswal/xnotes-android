package com.xnotes.core.handwriting

import org.junit.Assert.assertEquals
import org.junit.Test

class InkLinesTest {
    private fun stroke(x: Double, top: Double, bottom: Double) =
        InkStroke(listOf(InkPoint(x, top, 0), InkPoint(x + 5, bottom, 10)))

    @Test
    fun strokesOnOneRowFormOneLineLeftToRight() {
        val b = stroke(60.0, 100.0, 130.0)
        val a = stroke(10.0, 98.0, 128.0)
        val lines = InkLines.group(listOf(b, a))
        assertEquals(1, lines.size)
        assertEquals(listOf(a, b), lines[0])
    }

    @Test
    fun rowsComeBackTopToBottom() {
        val low = stroke(10.0, 200.0, 230.0)
        val high = stroke(10.0, 100.0, 130.0)
        val lines = InkLines.group(listOf(low, high))
        assertEquals(listOf(listOf(high), listOf(low)), lines)
    }

    @Test
    fun tallLetterStillJoinsItsRow() {
        val short = stroke(10.0, 110.0, 130.0)
        val tall = stroke(40.0, 90.0, 135.0)
        assertEquals(1, InkLines.group(listOf(short, tall)).size)
    }
}
