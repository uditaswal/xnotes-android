package com.xnotes.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a sheet is cut into pages for the PDF grid render, which is what Annotate as PDF puts ink on. */
class SheetPdfPlanTest {
    @Test fun aNarrowSheetStaysOnePortraitColumnBandAtFullSize() {
        val plan = SheetPdf.plan(List(3) { 112.0 }, rows = 100)
        assertFalse(plan.landscape)
        assertEquals(0.75f, plan.scale, 1e-6f)
        assertEquals(listOf(0..2), plan.columns)
        assertTrue(plan.rowsPerPage in 30..60)
    }

    @Test fun aWideSheetTurnsLandscapeShrinksAndSplitsIntoBandsOfColumns() {
        val plan = SheetPdf.plan(List(20) { 112.0 }, rows = 10)
        assertTrue(plan.landscape)
        assertEquals(0.5f, plan.scale, 1e-6f)
        assertTrue(plan.columns.size >= 2)
        // Every column lands in exactly one band, in order.
        assertEquals((0 until 20).toList(), plan.columns.flatMap { it.toList() })
    }

    @Test fun aSheetThatJustFitsLandscapeKeepsItsNaturalSize() {
        val plan = SheetPdf.plan(List(8) { 112.0 }, rows = 5) // 8 * 112 + 34 = 930 units, 697 points
        assertTrue(plan.landscape)
        assertEquals(0.75f, plan.scale, 1e-6f)
        assertEquals(1, plan.columns.size)
    }

    @Test fun anEmptySheetStillGetsAPage() {
        val plan = SheetPdf.plan(listOf(112.0), rows = 1)
        assertEquals(1, plan.columns.size)
        assertTrue(plan.rowsPerPage >= 1)
    }
}
