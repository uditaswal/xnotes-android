package com.xnotes.core.model

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Renderer
import java.util.UUID

/** One message in a comment thread: the first is the comment, the rest are replies. */
data class CommentMessage(
    val author: String,
    val created: Long,
    val text: String,
    val id: String = UUID.randomUUID().toString(),
)

/** What can change about a thread after it is made: its messages and whether it is settled. */
data class CommentContent(val messages: List<CommentMessage> = emptyList(), val resolved: Boolean = false)

/**
 * A discussion pinned to text, ink or an area of a page. The editor draws its speech-bubble marker
 * in the margin, and PDF export writes it as a /Text annotation with /IRT replies.
 * [target] is the commented area in page space, [quote] the words it covers when it covers any.
 */
class CommentThread(
    anchor: Pt,
    val target: Rect? = null,
    val quote: String = "",
    val id: String = UUID.randomUUID().toString(),
    content: CommentContent = CommentContent(),
) : CanvasItem {
    override val kind = KIND
    override val resizable = false
    override var locked = false

    @Volatile var anchor = anchor
    @Volatile var content = content

    val author: String get() = content.messages.firstOrNull()?.author.orEmpty()
    val created: Long get() = content.messages.firstOrNull()?.created ?: 0L
    val resolved: Boolean get() = content.resolved
    val preview: String
        get() = content.messages.firstOrNull()?.text.orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()

    // The marker is Compose chrome and the PDF annotation is written on export: nothing is inked.
    override fun paint(r: Renderer) {}
    override fun bounds(): Rect = Rect(anchor.x, anchor.y, 0.0, 0.0)
    override fun contains(p: Pt) = false
    override fun intersectsCircle(cx: Double, cy: Double, radius: Double) = false
    override fun centroid() = anchor
    override fun translate(dx: Double, dy: Double) { anchor = Pt(anchor.x + dx, anchor.y + dy) }
    override fun snapshotGeometry(): GeometrySnapshot = CommentAnchor(anchor)
    override fun restoreGeometry(snap: GeometrySnapshot) {
        if (snap is CommentAnchor) anchor = snap.point
    }
    override fun applyTransform(t: Affine) { anchor = t.apply(anchor) }

    companion object {
        const val KIND = "comment"
        const val MAX_TEXT = 8_192
        const val MAX_MESSAGES = 500
    }
}

private data class CommentAnchor(val point: Pt) : GeometrySnapshot
