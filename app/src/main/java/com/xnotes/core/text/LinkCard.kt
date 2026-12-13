package com.xnotes.core.text

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.Renderer
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg

/** Draw a compact video link using the same renderer as the surrounding text. */
internal fun paintLinkCard(r: Renderer, line: PlacedLine, seg: Seg, title: String, color: Rgba) {
    val box = Rect(seg.x, line.top, line.caretX(seg.end) - seg.x, line.height)
    val inset = FlowLayout.LINK_CARD_INSET
    r.fillRect(box, color.withAlpha(32))
    r.save()
    r.clipRect(box)
    val x = box.left + inset * 0.65
    val y = line.baseline - 5.0
    r.fillPath(listOf(VectorContour(Pt(x, y - 6), listOf(
        VectorSeg.Line(Pt(x + 10, y)), VectorSeg.Line(Pt(x, y + 6)),
    ), closed = true)), color)
    r.drawTextRun(title, box.left + inset * 2, line.baseline, seg.font, color)
    r.restore()
}
