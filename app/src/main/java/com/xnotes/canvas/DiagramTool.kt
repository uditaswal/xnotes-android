package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.ConnectorPresets
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.shapes.ShapePresets
import com.xnotes.core.shapes.Sloppiness
import com.xnotes.core.tools.ShapeConfig

/** What the Diagram bar's pointer does next: select, or draw one kind of box, line or note. */
enum class DiagramPick(val id: String) {
    SELECT("select"),
    RECTANGLE("rectangle"),
    ELLIPSE("ellipse"),
    DIAMOND("diamond"),
    LINE("line"),
    ARROW("arrow"),
    ELBOW_ARROW("elbow_arrow"),
    TEXT("text"),
    STICKY("sticky"),
    FRAME("frame");

    /** True for the picks that draw a connector, which glues to shapes and follows them. */
    val isConnector: Boolean get() = this == LINE || this == ARROW || this == ELBOW_ARROW

    /** True for the picks that drag out a closed shape, which a plain tap also places at a default size. */
    val isBox: Boolean get() = this == RECTANGLE || this == ELLIPSE || this == DIAMOND || this == STICKY || this == FRAME
}

/** How a closed shape is filled: not at all, with hatch strokes, or solid. */
enum class DiagramFill(val id: String) { NONE("none"), HATCH("hatch"), SOLID("solid") }

/** The arrowheads the bar offers, each one of the engine's [Head]s. */
enum class DiagramHead(val id: String, val head: Head) {
    NONE("none", Head.NONE),
    ARROW("arrow", Head.OPEN),
    TRIANGLE("triangle", Head.FILLED),
    DOT("dot", Head.DOT),
    BAR("bar", Head.BAR);

    companion object {
        fun of(head: Head): DiagramHead = entries.firstOrNull { it.head == head } ?: NONE
    }
}

/**
 * Everything the Diagram bar chooses: the pointer, and the style new things are drawn in. The
 * outline colour is the toolbar's active ink, so it is not held here. Immutable.
 */
data class DiagramStyle(
    val pick: DiagramPick = DiagramPick.RECTANGLE,
    val fill: DiagramFill = DiagramFill.NONE,
    val width: Double = 3.0,
    val sloppiness: Sloppiness = Sloppiness.ARCHITECT,
    /** The heads an arrow or elbow arrow ends in; a plain line has none whatever these say. */
    val headStart: DiagramHead = DiagramHead.NONE,
    val headEnd: DiagramHead = DiagramHead.ARROW,
) {
    /** The shape engine's config that draws this style, so the Diagram tool reuses the Shape tool's drag, glue and routing. */
    fun toConfig(): ShapeConfig {
        val base = ShapeConfig(strokeWidth = width, sloppiness = sloppiness.level)
        if (pick.isConnector) {
            val chip = ConnectorPresets.byKey(
                when (pick) {
                    DiagramPick.ELBOW_ARROW -> "conn_elbow_arrow"
                    DiagramPick.ARROW -> "conn_straight_arrow"
                    else -> "conn_straight"
                },
            ) ?: return base
            val plain = pick == DiagramPick.LINE
            return base.choose(chip).copy(
                headStart = if (plain) Head.NONE else headStart.head,
                headEnd = if (plain) Head.NONE else headEnd.head,
            )
        }
        val chip = ShapePresets.byKey(
            when (pick) {
                DiagramPick.ELLIPSE -> "ellipse"
                DiagramPick.DIAMOND -> "flow_decision"
                else -> "rectangle"
            },
        ) ?: ShapePresets.forKind(ShapeKind.RECTANGLE)
        val chosen = base.choose(chip)
        return when (pick) {
            DiagramPick.STICKY -> chosen.copy(fill = true, fillColor = STICKY_YELLOW, fillAlpha = 1.0, strokeWidth = STICKY_WIDTH)
            DiagramPick.FRAME -> chosen.copy(dashed = true, strokeWidth = FRAME_WIDTH, dashLength = FRAME_DASH, dashGap = FRAME_DASH)
            else -> when (fill) {
                DiagramFill.NONE -> chosen
                DiagramFill.HATCH -> chosen.copy(fill = true, hatched = true, fillAlpha = HATCH_ALPHA)
                DiagramFill.SOLID -> chosen.copy(fill = true, fillAlpha = 1.0)
            }
        }
    }

    companion object {
        val STICKY_YELLOW = Rgba(255, 230, 128)
        private const val STICKY_WIDTH = 1.5
        private const val FRAME_WIDTH = 2.0
        private const val FRAME_DASH = 12.0
        private const val HATCH_ALPHA = 0.8
    }
}

/** The behaviours of the Diagram tool that are plain geometry, kept apart from the controller so they can be tested. */
object DiagramTool {

    /** The side a tapped box is, in content px, by pick. */
    fun defaultSize(pick: DiagramPick): Pair<Double, Double> = when (pick) {
        DiagramPick.STICKY -> 170.0 to 170.0
        DiagramPick.FRAME -> 420.0 to 300.0
        DiagramPick.ELLIPSE -> 160.0 to 100.0
        DiagramPick.DIAMOND -> 150.0 to 110.0
        else -> 160.0 to 90.0
    }

    /** A default-size shape of [style] centred on page point [at], in [ink]; null when the pick draws no box. */
    fun tapShape(style: DiagramStyle, at: Pt, ink: Rgba): ShapeItem? {
        if (!style.pick.isBox) return null
        val (w, h) = defaultSize(style.pick)
        val config = style.toConfig()
        val shape = config.startShape(Pt(at.x - w / 2.0, at.y - h / 2.0), ink, config.strokeWidth)
        shape.end = Pt(at.x + w / 2.0, at.y + h / 2.0)
        return shape
    }
}
