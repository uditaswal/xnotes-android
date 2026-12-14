package com.xnotes.core.legal

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageStampsTest {
    @Test fun batesNumbersPadAndGrow() {
        val bates = BatesNumbering("CASE-", 98, 2)
        assertEquals("CASE-98", bates.label(0))
        assertEquals("CASE-100", bates.label(2))
        assertEquals("CASE-0009", BatesNumbering("CASE-", 9, 4).label(0))
    }

    @Test fun batesNumbersForThreePagesStartAtTheEnteredNumber() {
        val bates = BatesNumbering("ABC", 1, 6)
        assertEquals(listOf("ABC000001", "ABC000002", "ABC000003"), (0..2).map(bates::label))
    }

    @Test fun stampTrimsCustomTextAndAppendsAnOptionalDate() {
        val date = LocalDate.of(2026, 12, 14)
        assertEquals("RECEIVED 2026-12-14", pageStampText(" RECEIVED ", date))
        assertEquals("For review", pageStampText(" For review ", null))
        assertEquals("2026-12-14", pageStampText(" ", date))
        assertEquals("", pageStampText(" ", null))
    }

    @Test fun detectsSequenceOverflow() {
        val bates = BatesNumbering("", Long.MAX_VALUE, 1)
        assertTrue(bates.covers(1))
        assertFalse(bates.covers(2))
    }

    @Test fun readsOnlyOrderedInBoundsRanges() {
        assertEquals(1..3, parsePageRange("2 – 4", 4))
        assertEquals(0..0, parsePageRange("1", 4))
        for (invalid in listOf("", "0", "2-1", "3-5", "1-2-3", "1-")) {
            assertNull(parsePageRange(invalid, 4))
        }
    }

    @Test fun splitAcceptsDisjointRangesInRequestedOrder() {
        assertEquals(listOf(4..5, 0..1, 3..3), parseSplitRanges("5-6, 1-2, 4", 6))
        assertEquals(listOf(0..1, 2..2), parseSplitRanges("1–2 / 3", 3))
        assertNull(parseSplitRanges("1-3, 3-5", 6))
        assertNull(parseSplitRanges("1-3", 6))
        assertNull(parseSplitRanges("1-3, 7", 6))
    }

    @Test fun alignsAllSixAnchorsOnPageWithMargins() {
        val page = Rect(-20.0, -30.0, 200.0, 300.0)
        val stamp = Rect(-5.0, -6.0, 40.0, 30.0)
        val expected = listOf(
            Pt(-5.0, -14.0), Pt(65.0, -14.0), Pt(135.0, -14.0),
            Pt(-5.0, 236.0), Pt(65.0, 236.0), Pt(135.0, 236.0),
        )
        assertEquals(expected, StampAnchor.entries.map { it.place(page, stamp, 10.0) })
        assertNull(StampAnchor.TOP_LEFT.place(page, stamp.copy(w = 201.0), 10.0))
    }
}
