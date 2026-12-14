package com.xnotes.canvas

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.pdf.PdfPageGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The in-place PDF text editor's mapping between PDF points and view pixels, at zoom and turned. */
class PdfInlineEditGeometryTest {
    private val letter = PdfPageGeometry.of(0.0, 0.0, 612.0, 792.0, 0)

    private fun near(expected: Pt, actual: Pt?) {
        assertNotNull(actual)
        assertEquals(expected.x, actual!!.x, 1e-6)
        assertEquals(expected.y, actual.y, 1e-6)
    }

    @Test fun anUprightPageAtZoomMapsPointsToPixelsAndBack() {
        // 144 dpi: two page pixels a point; the view zooms 1.5x and starts 10, 20 px in.
        val toView = Affine(1.5, 0.0, 0.0, 1.5, 10.0, 20.0)
        val g = PdfInlineEditGeometry(letter, pxPerPt = 2.0, pageToView = toView)
        // User (72, 700) is 92 pt down from the top: page px (144, 184), view (226, 296).
        near(Pt(226.0, 296.0), g.toView(72.0, 700.0))
        near(Pt(72.0, 700.0), g.toUser(Pt(226.0, 296.0)))
        assertEquals(3.0, g.scale, 1e-9)
        assertEquals(0.0, g.textAngle(0.0), 1e-9)
        assertEquals(0.0, g.viewTurn, 1e-9)
    }

    @Test fun doublingTheZoomDoublesTheDistancesOnScreen() {
        val at100 = PdfInlineEditGeometry(letter, 2.0, Affine(1.0, 0.0, 0.0, 1.0, 0.0, 0.0))
        val at200 = PdfInlineEditGeometry(letter, 2.0, Affine(2.0, 0.0, 0.0, 2.0, 0.0, 0.0))
        val a = at100.toView(100.0, 500.0)
        val b = at200.toView(100.0, 500.0)
        near(Pt(a.x * 2, a.y * 2), b)
        assertEquals(at100.scale * 2, at200.scale, 1e-9)
    }

    @Test fun aRotatedPageTurnsItsTextOnScreen() {
        // /Rotate 90: text running right in user space runs down the screen.
        val g = PdfInlineEditGeometry(PdfPageGeometry.of(0.0, 0.0, 612.0, 792.0, 90), 1.0, Affine.IDENTITY)
        near(Pt(700.0, 72.0), g.toView(72.0, 700.0))
        assertEquals(90.0, g.textAngle(0.0), 1e-9)
        near(Pt(72.0, 700.0), g.toUser(Pt(700.0, 72.0)))
    }

    @Test fun aTurnedViewTurnsThePageAndRoundTrips() {
        // The canvas turns pages a quarter clockwise: page x runs down, page y runs left.
        val toView = PdfInlineEditGeometry.pageToView(Pt(500.0, 0.0), Pt(500.0, 1.0), Pt(499.0, 0.0))
        val g = PdfInlineEditGeometry(letter, 1.0, toView)
        assertEquals(90.0, g.viewTurn, 1e-9)
        assertEquals(90.0, g.textAngle(0.0), 1e-9)
        val user = Pt(300.0, 400.0)
        near(user, g.toUser(g.toView(user.x, user.y)))
    }

    @Test fun textTurnedOnThePageKeepsItsAngle() {
        val g = PdfInlineEditGeometry(letter, 1.0, Affine.IDENTITY)
        // 90 degrees counterclockwise in user space (y up) is straight up the screen (y down).
        assertEquals(-90.0, g.textAngle(90.0), 1e-9)
    }

    @Test fun aRectMapsToTheBoxAroundItsCorners() {
        val g = PdfInlineEditGeometry(letter, 2.0, Affine.IDENTITY)
        val r = g.rectToView(doubleArrayOf(72.0, 690.0, 172.0, 702.0))
        assertEquals(144.0, r.left, 1e-9)
        assertEquals(2 * (792.0 - 702.0), r.top, 1e-9)
        assertEquals(200.0, r.w, 1e-9)
        assertEquals(24.0, r.h, 1e-9)
        val d = g.rectToDisplay(doubleArrayOf(72.0, 690.0, 172.0, 702.0))
        assertEquals(90.0, d.top, 1e-9)
        assertEquals(12.0, d.h, 1e-9)
    }

    @Test fun roomInsertedOnThePageShiftsWhatIsBelowIt() {
        // 50 px of room opened at page y 50: what was below it is drawn 50 px lower.
        val g = PdfInlineEditGeometry(
            letter, 1.0, Affine.IDENTITY,
            toRoomed = { p -> if (p.y > 50.0) Pt(p.x, p.y + 50.0) else p },
            fromRoomed = { p -> when { p.y <= 50.0 -> p; p.y < 100.0 -> null; else -> Pt(p.x, p.y - 50.0) } },
        )
        near(Pt(72.0, 92.0 + 50.0), g.toView(72.0, 700.0))
        near(Pt(72.0, 700.0), g.userOfPage(Pt(72.0, 142.0)))
        assertNull(g.userOfPage(Pt(72.0, 70.0)))
    }

    @Test fun aTapPicksTheSmallestParagraphHoldingIt() {
        val page = doubleArrayOf(50.0, 50.0, 560.0, 740.0)
        val line = doubleArrayOf(72.0, 697.0, 200.0, 709.0)
        val other = doubleArrayOf(72.0, 397.0, 200.0, 409.0)
        val rects = listOf(page, line, other)
        assertEquals(1, PdfInlineEditLayout.pick(rects, Pt(100.0, 700.0), slop = 0.0))
        assertEquals(0, PdfInlineEditLayout.pick(rects, Pt(300.0, 600.0), slop = 0.0))
        assertEquals(-1, PdfInlineEditLayout.pick(listOf(line), Pt(100.0, 712.0), slop = 0.0))
        assertEquals(0, PdfInlineEditLayout.pick(listOf(line), Pt(100.0, 712.0), slop = 4.0))
    }

    @Test fun rowPitchComesFromTheBaselines() {
        val rows = listOf(doubleArrayOf(72.0, 700.0), doubleArrayOf(72.0, 686.0))
        assertEquals(14.0, PdfInlineEditLayout.rowPitch(rows, 12.0), 1e-9)
        assertEquals(12.0 * PdfInlineEditLayout.ORDINARY_LEADING, PdfInlineEditLayout.rowPitch(rows.take(1), 12.0), 1e-9)
        val first = PdfInlineEditLayout.firstBaseline(doubleArrayOf(60.0, 680.0, 300.0, 710.0), rows, 0.0, 12.0)
        near(Pt(60.0, 700.0), first)
    }
}
