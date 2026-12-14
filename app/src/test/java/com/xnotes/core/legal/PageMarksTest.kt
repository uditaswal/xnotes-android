package com.xnotes.core.legal

import java.time.LocalDate
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageMarksTest {
    private val date = LocalDate.of(2026, 12, 14)

    @Test fun tokensExpandInOnePassAndLeaveOtherBracesAlone() {
        val context = MarkContext(2, 9, date, "brief {page}", "ABC000002")
        assertEquals(
            "Page 2 of 9 | 2026-12-14 | brief {page} | ABC000002 | {other}",
            expandMarkTokens("Page {page} of {pages} | {date} | {file} | {bates} | {other}", context),
        )
    }

    @Test fun rangeAndOddEvenAndSkipFirstCombine() {
        assertEquals(listOf(0, 1, 2, 3, 4), PageSelection().pages(5))
        assertEquals(listOf(0, 2, 4), PageSelection(parity = PageParity.ODD).pages(5))
        assertEquals(listOf(1, 3), PageSelection(parity = PageParity.EVEN).pages(5))
        assertEquals(listOf(1, 2, 3, 4), PageSelection(skipFirst = true).pages(5))
        assertEquals(listOf(2, 4), PageSelection(1..4, PageParity.ODD).pages(5))
        assertEquals(listOf(3), PageSelection(2..3, PageParity.EVEN, skipFirst = true).pages(5))
        assertEquals(emptyList<Int>(), PageSelection(0..0, skipFirst = true).pages(5))
        assertEquals(listOf(0, 1), PageSelection(0..9).pages(2))
    }

    @Test fun pageNumberFormats() {
        assertEquals("3", PageNumberFormat.PLAIN.format(3, 9))
        assertEquals("Page 3", PageNumberFormat.PAGE_N.format(3, 9))
        assertEquals("Page 3 of 9", PageNumberFormat.PAGE_N_OF_M.format(3, 9))
        assertEquals("-3-", PageNumberFormat.DASHED.format(3, 9))
        assertEquals("iv", PageNumberFormat.ROMAN_LOWER.format(4, 9))
        assertEquals("XIV", PageNumberFormat.ROMAN_UPPER.format(14, 20))
        assertEquals("0", PageNumberFormat.ROMAN_LOWER.format(0, 20))
    }

    @Test fun romanNumeralsCoverTheUsualRange() {
        assertEquals("MCMXCIV", toRoman(1994))
        assertEquals("MMMCMXCIX", toRoman(3999))
        assertNull(toRoman(0))
        assertNull(toRoman(4000))
    }

    @Test fun headerAndFooterSlotsExpandPerPage() {
        val slots = listOf(
            MarkSlot("{file}", StampAnchor.TOP_LEFT),
            MarkSlot("   ", StampAnchor.TOP_RIGHT),
            MarkSlot("Page {page} of {pages}", StampAnchor.BOTTOM_CENTER),
        )
        val marks = planHeaderFooter(slots, PageSelection(), 3, "Brief", date)
        assertEquals(6, marks.size)
        assertEquals(
            listOf("Page 1 of 3", "Page 2 of 3", "Page 3 of 3"),
            marks.filter { it.anchor == StampAnchor.BOTTOM_CENTER }.map { it.text },
        )
        assertTrue(marks.none { it.anchor == StampAnchor.TOP_RIGHT })
    }

    @Test fun batesTokenCountsFromTheFirstMarkedPage() {
        val marks = planHeaderFooter(
            listOf(MarkSlot("{bates}", StampAnchor.BOTTOM_RIGHT)),
            PageSelection(1..2), 4, "f", date, bates = BatesNumbering("X", 1, 3),
        )
        assertEquals(listOf(1 to "X001", 2 to "X002"), marks.map { it.pageIndex to it.text })
    }

    @Test fun pageNumbersStartAtTheChosenNumberAndSkipTheFirstPage() {
        val marks = planPageNumbers(PageNumberFormat.ROMAN_LOWER, StampAnchor.BOTTOM_CENTER, PageSelection(skipFirst = true), 3, firstNumber = 1)
        assertEquals(listOf(1 to "ii", 2 to "iii"), marks.map { it.pageIndex to it.text })
        val shifted = planPageNumbers(PageNumberFormat.PLAIN, StampAnchor.TOP_RIGHT, PageSelection(), 2, firstNumber = 5)
        assertEquals(listOf("5", "6"), shifted.map { it.text })
    }

    @Test fun batesPlanRefusesARunThatOverflows() {
        assertNull(planBates(BatesNumbering("", Long.MAX_VALUE, 1), StampAnchor.BOTTOM_RIGHT, PageSelection(), 2))
        val plan = planBates(BatesNumbering("A", 7, 2), StampAnchor.BOTTOM_RIGHT, PageSelection(parity = PageParity.EVEN), 4)
        assertEquals(listOf(1 to "A07", 3 to "A08"), plan?.map { it.pageIndex to it.text })
    }

    @Test fun diagonalWatermarkFitsInsideThePage() {
        val angle = watermarkAngle(true)
        assertEquals(0.0, watermarkAngle(false), 0.0)
        val scale = watermarkScale(400.0, 100.0, angle, 600.0, 800.0)
        val turnedW = 400 * scale * abs(Math.cos(angle)) + 100 * scale * abs(Math.sin(angle))
        assertTrue(turnedW <= 600.0 * 0.8 + 1e-6)
        assertEquals(0.0, watermarkScale(0.0, 10.0, angle, 600.0, 800.0), 0.0)
    }
}
