package com.xnotes.canvas

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pdf.PdfPageGeometry
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Where a point of a PDF page's user space lands on screen, and back: what lets the in-place text
 * editor sit exactly over a paragraph of the page.
 *
 * The chain runs through the page's own display map ([pdf]: user space to points as shown, its
 * /Rotate and the note's turn applied), the note page's pixels a point ([pxPerPt], the note's dpi
 * over 72), any room Insert space opened on the page ([toRoomed], [fromRoomed]), and the canvas's
 * zoom, scroll and rotation ([pageToView]: page pixels to view pixels).
 */
class PdfInlineEditGeometry(
    private val pdf: PdfPageGeometry,
    private val pxPerPt: Double,
    private val pageToView: Affine,
    private val toRoomed: (Pt) -> Pt = { it },
    private val fromRoomed: (Pt) -> Pt? = { it },
) {
    /** User-space point ([x], [y]) in view pixels. */
    fun toView(x: Double, y: Double): Pt = displayToView(pdf.toDisplay(x, y))

    /** A point in the page's display points (top-left origin) in view pixels. */
    fun displayToView(display: Pt): Pt = pageToView.apply(toRoomed(Pt(display.x * pxPerPt, display.y * pxPerPt)))

    /** A view pixel in user space; null where nothing of the PDF is drawn (in room, or a degenerate view). */
    fun toUser(view: Pt): Pt? {
        val det = pageToView.determinant
        if (det == 0.0) return null
        val dx = view.x - pageToView.e
        val dy = view.y - pageToView.f
        return userOfPage(Pt((pageToView.d * dx - pageToView.c * dy) / det, (pageToView.a * dy - pageToView.b * dx) / det))
    }

    /** A point of the note page, in page pixels, in user space; null in room Insert space opened. */
    fun userOfPage(page: Pt): Pt? {
        val source = fromRoomed(page) ?: return null
        return pdf.toUser(source.x / pxPerPt, source.y / pxPerPt)
    }

    /** View pixels a PDF point: the page's own map is a turn and a shift, so only the dpi and the zoom scale it. */
    val scale: Double get() = pxPerPt * pageToView.linearScale

    /** How far the canvas turns the page clockwise on screen, in degrees (0 unless the view is rotated). */
    val viewTurn: Double get() = Math.toDegrees(atan2(pageToView.b, pageToView.a))

    /**
     * The on-screen angle, in degrees clockwise, of a baseline that turns [rotation] degrees
     * counterclockwise in user space: what the text field is turned by.
     */
    fun textAngle(rotation: Double): Double {
        val r = Math.toRadians(rotation)
        val o = toView(0.0, 0.0)
        val t = toView(cos(r), sin(r))
        return Math.toDegrees(atan2(t.y - o.y, t.x - o.x))
    }

    /** The view-pixel box around a user-space rect `[x0, y0, x1, y1]`. */
    fun rectToView(r: DoubleArray): Rect = bounds(corners(r).map { toView(it.x, it.y) })

    /** The box around a user-space rect in the page's display points, where PDFium draws it. */
    fun rectToDisplay(r: DoubleArray): Rect = bounds(corners(r).map { pdf.toDisplay(it.x, it.y) })

    private fun corners(r: DoubleArray): List<Pt> =
        listOf(Pt(r[0], r[1]), Pt(r[2], r[1]), Pt(r[2], r[3]), Pt(r[0], r[3]))

    private fun bounds(ps: List<Pt>): Rect {
        val l = ps.minOf { it.x }
        val t = ps.minOf { it.y }
        return Rect(l, t, ps.maxOf { it.x } - l, ps.maxOf { it.y } - t)
    }

    companion object {
        /**
         * The page-to-view map from where three page points land, as the canvas reports them: the
         * page's origin and one pixel along each axis. The canvas only scales, shifts and turns by
         * quarter turns, so three points fix it.
         */
        fun pageToView(origin: Pt, alongX: Pt, alongY: Pt): Affine =
            Affine(alongX.x - origin.x, alongX.y - origin.y, alongY.x - origin.x, alongY.y - origin.y, origin.x, origin.y)
    }
}

/** The arithmetic of picking and placing a paragraph, apart from Android so it is tested on the JVM. */
object PdfInlineEditLayout {
    /**
     * The paragraph a tap at user point [at] means: of the boxes ([rects], `[x0, y0, x1, y1]`)
     * grown by [slop] points that hold it, the smallest, so a word inside a larger block of text
     * still takes its own line. -1 when none does.
     */
    fun pick(rects: List<DoubleArray>, at: Pt, slop: Double): Int {
        var best = -1
        var bestArea = Double.MAX_VALUE
        rects.forEachIndexed { i, r ->
            if (at.x >= r[0] - slop && at.x <= r[2] + slop && at.y >= r[1] - slop && at.y <= r[3] + slop) {
                val area = (r[2] - r[0]) * (r[3] - r[1])
                if (area < bestArea) {
                    best = i
                    bestArea = area
                }
            }
        }
        return best
    }

    /** The distance between a paragraph's rows in points: its first two baselines apart, else [size] at ordinary leading. */
    fun rowPitch(baselines: List<DoubleArray>, size: Double): Double {
        if (baselines.size < 2) return size * ORDINARY_LEADING
        val a = baselines[0]
        val b = baselines[1]
        val d = hypot(b[0] - a[0], b[1] - a[1])
        return if (d > size * 0.5) d else size * ORDINARY_LEADING
    }

    /**
     * Where the field's first baseline starts in user space: the first row's own start for turned
     * text, else the paragraph's left edge at the first row's baseline, so rows that start further
     * in (a centred title) still sit in a field as wide as the paragraph.
     */
    fun firstBaseline(rect: DoubleArray, baselines: List<DoubleArray>, rotation: Double, size: Double): Pt {
        val first = baselines.firstOrNull() ?: return Pt(rect[0], rect[1] + size * 0.25)
        return if (rotation == 0.0) Pt(rect[0], first[1]) else Pt(first[0], first[1])
    }

    /** Line spacing as a multiple of the size, where nothing else says. */
    const val ORDINARY_LEADING = 1.2
}
