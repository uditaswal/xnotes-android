package com.xnotes.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionBarLayoutTest {
    @Test fun quickActionsStayDirectAndWrapOnNarrowScreens() {
        val rows = pdfSelectionQuickRows(2, writable = true, commentInline = false,
            hasItems = true, hasImage = true, canAddSticky = true)
        assertEquals(listOf(
            listOf(PdfSelectionQuickAction.COMMENT, PdfSelectionQuickAction.PASTE),
            listOf(PdfSelectionQuickAction.PASTE_IMAGE, PdfSelectionQuickAction.INSERT_IMAGE),
            listOf(PdfSelectionQuickAction.STICKY),
        ), rows)
        val wide = pdfSelectionQuickRows(8, writable = true, commentInline = true,
            hasItems = false, hasImage = false, canAddSticky = true)
        assertEquals(listOf(listOf(PdfSelectionQuickAction.INSERT_IMAGE, PdfSelectionQuickAction.STICKY)), wide)
        assertTrue(pdfSelectionQuickRows(2, writable = false, commentInline = false,
            hasItems = true, hasImage = true, canAddSticky = true).isEmpty())
    }

    @Test fun aWideWritableBarKeepsItsActionsInline() {
        val layout = PdfSelectionBarLayout.fit(8, marks = 4, writable = true, externalActions = false)
        assertEquals(PdfSelectionBarLayout(true, true, true, 4, false), layout)
        assertEquals(8, layout.iconCount(writable = true))
    }

    @Test fun aNarrowBarReservesMoreAndMovesMarksThatDoNotFit() {
        val layout = PdfSelectionBarLayout.fit(5, marks = 4, writable = true, externalActions = true)
        assertEquals(PdfSelectionBarLayout(true, true, false, 2, true), layout)
        assertEquals(5, layout.iconCount(writable = true))
    }

    @Test fun moreKeepsActionsAccessibleOnTheNarrowestBar() {
        val layout = PdfSelectionBarLayout.fit(1, marks = 4, writable = true, externalActions = false)
        assertEquals(PdfSelectionBarLayout(false, false, false, 0, true), layout)
        assertEquals(1, layout.iconCount(writable = true))
    }

    @Test fun readOnlyBarKeepsTheThreeReadingActions() {
        val layout = PdfSelectionBarLayout.fit(3, marks = 0, writable = false, externalActions = false)
        assertTrue(layout.detailsInline)
        assertFalse(layout.overflow)
        assertEquals(3, layout.iconCount(writable = false))
    }
}
