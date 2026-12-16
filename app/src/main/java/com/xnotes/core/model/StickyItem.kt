package com.xnotes.core.model

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Renderer
import java.util.UUID

/** The six paper colours shared by page flags, cards and PDF annotations. */
enum class StickyColor(val id: String, val paper: Rgba) {
    YELLOW("yellow", Rgba(255, 236, 157)),
    PEACH("peach", Rgba(255, 211, 175)),
    PINK("pink", Rgba(249, 207, 221)),
    LILAC("lilac", Rgba(225, 212, 248)),
    BLUE("blue", Rgba(201, 227, 250)),
    MINT("mint", Rgba(203, 236, 207));

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: YELLOW
    }
}

data class StickyContent(
    val text: String = "",
    val color: StickyColor = StickyColor.YELLOW,
    val title: String = "",
)

/** A note at a page-local or world anchor. The editor draws its flag outside the paper. */
class StickyItem(
    anchor: Pt,
    val author: String = "",
    val created: Long = System.currentTimeMillis(),
    val id: String = UUID.randomUUID().toString(),
    content: StickyContent = StickyContent(),
) : CanvasItem {
    override val kind = KIND
    override val resizable = false
    override var locked = false

    @Volatile var anchor = anchor
    @Volatile var content = content

    val preview: String get() = content.title.trim().ifBlank {
        content.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
    }

    // PDF export writes a native annotation. The canvas, thumbnails and image exports have no ink to draw.
    override fun paint(r: Renderer) {}
    override fun bounds(): Rect = Rect(anchor.x, anchor.y, 0.0, 0.0)
    override fun contains(p: Pt) = false
    override fun intersectsCircle(cx: Double, cy: Double, radius: Double) = false
    override fun centroid() = anchor
    override fun translate(dx: Double, dy: Double) { anchor = Pt(anchor.x + dx, anchor.y + dy) }
    override fun snapshotGeometry(): GeometrySnapshot = StickyAnchor(anchor)
    override fun restoreGeometry(snap: GeometrySnapshot) {
        if (snap is StickyAnchor) anchor = snap.point
    }
    override fun applyTransform(t: Affine) { anchor = t.apply(anchor) }

    companion object {
        const val KIND = "sticky"
        const val MAX_TEXT = 16_384
        const val MAX_TITLE = 160
    }
}

private data class StickyAnchor(val point: Pt) : GeometrySnapshot
