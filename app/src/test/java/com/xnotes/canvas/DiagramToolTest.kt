package com.xnotes.canvas

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Glue
import com.xnotes.core.model.GlueFollow
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Routing
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.shapes.Sloppiness
import com.xnotes.core.tools.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagramToolTest {

    private val ink = Rgba(20, 30, 40)

    private fun rect(l: Double, t: Double, r: Double, b: Double) = ShapeItem(ShapeKind.RECTANGLE, Pt(l, t), Pt(r, b), ink)

    private fun near(want: Pt, got: Pt) = assertTrue("$want vs $got", want.distanceTo(got) < 1e-9)

    @Test fun theToolDrawsLikeTheShapeTool() {
        assertTrue(Tool.DIAGRAM.shapeLike)
        assertTrue(Tool.SHAPE.shapeLike)
        assertTrue(!Tool.PEN.shapeLike)
        assertTrue(Tool.DIAGRAM.fingerPansWhenOff)
    }

    @Test fun picksMapToTheEnginesChips() {
        assertEquals("rectangle", DiagramStyle(DiagramPick.RECTANGLE).toConfig().preset)
        assertEquals("ellipse", DiagramStyle(DiagramPick.ELLIPSE).toConfig().preset)
        assertEquals(ShapeKind.DIAMOND, DiagramStyle(DiagramPick.DIAMOND).toConfig().shape)
        assertEquals("conn_straight", DiagramStyle(DiagramPick.LINE).toConfig().preset)
        assertEquals("conn_straight_arrow", DiagramStyle(DiagramPick.ARROW).toConfig().preset)
        assertEquals("conn_elbow_arrow", DiagramStyle(DiagramPick.ELBOW_ARROW).toConfig().preset)
        assertNotNull(DiagramStyle(DiagramPick.ELBOW_ARROW).toConfig().connector)
        assertNull(DiagramStyle(DiagramPick.RECTANGLE).toConfig().connector)
    }

    @Test fun aPlainLineHasNoHeadsButAnArrowTakesTheChosenOnes() {
        val line = DiagramStyle(DiagramPick.LINE, headEnd = DiagramHead.TRIANGLE).toConfig()
        assertEquals(Head.NONE, line.headEnd)
        val arrow = DiagramStyle(DiagramPick.ARROW, headStart = DiagramHead.DOT, headEnd = DiagramHead.BAR).toConfig()
        assertEquals(Head.DOT, arrow.headStart)
        assertEquals(Head.BAR, arrow.headEnd)
    }

    @Test fun fillChoicesReachTheConfig() {
        assertTrue(!DiagramStyle(fill = DiagramFill.NONE).toConfig().fill)
        val hatch = DiagramStyle(fill = DiagramFill.HATCH).toConfig()
        assertTrue(hatch.fill && hatch.hatched)
        val solid = DiagramStyle(fill = DiagramFill.SOLID).toConfig()
        assertTrue(solid.fill && !solid.hatched && solid.fillAlpha == 1.0)
    }

    @Test fun sloppinessAndWidthReachTheShapesDrawn() {
        val config = DiagramStyle(DiagramPick.RECTANGLE, width = 5.0, sloppiness = Sloppiness.CARTOONIST, fill = DiagramFill.HATCH).toConfig()
        val shape = config.startShape(Pt(3.0, 4.0), ink, config.strokeWidth)
        assertEquals(2, shape.sloppiness)
        assertEquals(5.0, shape.strokeWidth, 0.0)
        assertTrue(shape.hatched)
        val again = config.startShape(Pt(3.0, 4.0), ink, config.strokeWidth)
        assertEquals(shape.roughSeed, again.roughSeed)
        assertTrue(shape.roughSeed != config.startShape(Pt(30.0, 4.0), ink, config.strokeWidth).roughSeed)
        val c = DiagramStyle(DiagramPick.ARROW, sloppiness = Sloppiness.ARTIST).toConfig().startConnector(ConnectorEnd(Pt(1.0, 2.0)), ink, 3.0)!!
        assertEquals(1, c.sloppiness)
    }

    @Test fun aTapPlacesADefaultSizeShapeCentredOnIt() {
        val s = DiagramTool.tapShape(DiagramStyle(DiagramPick.RECTANGLE), Pt(200.0, 100.0), ink)!!
        near(Pt(200.0, 100.0), s.box.center)
        val (w, h) = DiagramTool.defaultSize(DiagramPick.RECTANGLE)
        assertEquals(w, s.box.w, 1e-9)
        assertEquals(h, s.box.h, 1e-9)
        assertNull(DiagramTool.tapShape(DiagramStyle(DiagramPick.ARROW), Pt(0.0, 0.0), ink))
        assertNull(DiagramTool.tapShape(DiagramStyle(DiagramPick.SELECT), Pt(0.0, 0.0), ink))
    }

    @Test fun aStickyIsAYellowOpaqueBoxAndAFrameIsDashed() {
        val sticky = DiagramTool.tapShape(DiagramStyle(DiagramPick.STICKY), Pt(0.0, 0.0), ink)!!
        assertEquals(DiagramStyle.STICKY_YELLOW.r, sticky.fillRgba!!.r)
        assertEquals(255, sticky.fillRgba!!.a)
        val frame = DiagramTool.tapShape(DiagramStyle(DiagramPick.FRAME), Pt(0.0, 0.0), ink)!!
        assertTrue(frame.dashed)
        assertNull(frame.fillRgba)
    }

    @Test fun snapPullsACornerOntoAnotherShapesMiddle() {
        val others = listOf(Rect(100.0, 100.0, 100.0, 60.0))
        val p = DiagramGeometry.snap(Pt(152.0, 301.0), others, 8.0)
        assertEquals(150.0, p.x, 0.0)
        assertEquals(301.0, p.y, 0.0)
        val q = DiagramGeometry.snap(Pt(300.0, 300.0), others, 8.0)
        near(Pt(300.0, 300.0), q)
    }

    @Test fun alignLeftAndCenter() {
        val boxes = listOf(Rect(0.0, 0.0, 10.0, 10.0), Rect(30.0, 5.0, 20.0, 10.0))
        assertEquals(listOf(Pt(0.0, 0.0), Pt(-30.0, 0.0)), DiagramGeometry.deltas(boxes, AlignHow.LEFT))
        assertEquals(listOf(Pt(0.0, 0.0), Pt(0.0, -5.0)), DiagramGeometry.deltas(boxes, AlignHow.TOP))
        val centred = DiagramGeometry.deltas(boxes, AlignHow.CENTER)
        assertEquals(boxes[0].centerX + centred[0].x, boxes[1].centerX + centred[1].x, 1e-9)
    }

    @Test fun spreadKeepsTheEndsAndEvensTheGaps() {
        val boxes = listOf(Rect(0.0, 0.0, 10.0, 10.0), Rect(15.0, 0.0, 10.0, 10.0), Rect(90.0, 0.0, 10.0, 10.0))
        val d = DiagramGeometry.deltas(boxes, AlignHow.SPREAD_ACROSS)
        assertEquals(0.0, d[0].x, 1e-9)
        assertEquals(0.0, d[2].x, 1e-9)
        val gapA = (boxes[1].x + d[1].x) - boxes[0].right
        val gapB = boxes[2].x - (boxes[1].right + d[1].x)
        assertEquals(gapA, gapB, 1e-9)
        assertTrue(DiagramGeometry.deltas(boxes.take(2), AlignHow.SPREAD_ACROSS).all { it == Pt.ZERO })
    }

    @Test fun anArrowStaysGluedWhenTheShapeItJoinsIsMoved() {
        val a = rect(0.0, 0.0, 100.0, 60.0)
        val b = rect(300.0, 100.0, 400.0, 160.0)
        val c = ConnectorItem(
            Routing.STRAIGHT,
            ConnectorEnd(Glue.point(a, DiagramGeometry.pointFacing(a, DiagramSide.RIGHT))!!.at, a, DiagramGeometry.pointFacing(a, DiagramSide.RIGHT)),
            ConnectorEnd(Glue.point(b, DiagramGeometry.pointFacing(b, DiagramSide.LEFT))!!.at, b, DiagramGeometry.pointFacing(b, DiagramSide.LEFT)),
            ink,
        )
        val all = listOf<CanvasItem>(a, b, c)
        val follow = GlueFollow.of(listOf(b), all, { it in all })
        b.translate(50.0, 40.0)
        follow.follow(Affine.translateBy(50.0, 40.0))
        assertSame(b, c.end.target)
        near(Glue.point(b, c.end.point)!!.at, c.end.at)
        assertTrue(c.end.at.x > 340.0)
    }

    @Test fun reglueMovesAnEndOntoItsTargetsPoint() {
        val a = rect(0.0, 0.0, 100.0, 60.0)
        val i = DiagramGeometry.pointFacing(a, DiagramSide.RIGHT)
        val end = ConnectorEnd(Glue.point(a, i)!!.at, a, i)
        a.translate(40.0, 10.0)
        val moved = DiagramGeometry.reglue(end)
        assertSame(a, moved.target)
        near(Glue.point(a, i)!!.at, moved.at)
        val loose = ConnectorEnd(Pt(1.0, 1.0))
        assertSame(loose, DiagramGeometry.reglue(loose))
    }

    @Test fun aConnectedCopyIsGluedToBothAndPointsAtTheCopy() {
        val src = rect(0.0, 0.0, 100.0, 60.0)
        val copy = rect(0.0, 0.0, 100.0, 60.0)
        val link = DiagramGeometry.connectedCopy(src, copy, DiagramSide.RIGHT, 70.0)
        assertEquals(170.0, copy.box.x, 1e-9)
        assertEquals(30.0, copy.box.centerY, 1e-9)
        assertSame(src, link.start.target)
        assertSame(copy, link.end.target)
        assertEquals(Head.OPEN, link.headEnd)
        near(Glue.point(src, link.start.point)!!.at, link.start.at)
        near(Glue.point(copy, link.end.point)!!.at, link.end.at)
        assertTrue(link.end.at.x > link.start.at.x)
    }
}
