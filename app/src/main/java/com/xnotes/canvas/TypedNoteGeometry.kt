package com.xnotes.canvas

import com.xnotes.core.geometry.Rect

internal const val TYPED_NOTE_WIDTH_DP = 720
internal const val TYPED_NOTE_GUTTER_DP = 24

/** One centred reading column in the same coordinates the flow uses for text. */
internal val CanvasState.typedNoteWidth: Double
    get() {
        val viewport = (viewportW / devicePxPerDp).takeIf { it > 0 } ?: TYPED_NOTE_WIDTH_DP.toDouble()
        return (minOf(viewport, TYPED_NOTE_WIDTH_DP.toDouble()) - 2 * TYPED_NOTE_GUTTER_DP)
            .coerceAtLeast(1.0) * devicePxPerDp / zoom
    }

internal fun CanvasState.typedNoteRect(): Rect {
    val width = typedNoteWidth
    return Rect(
        ((viewportW / zoom - width) / 2).coerceAtLeast(0.0),
        8 * devicePxPerDp / zoom,
        width,
        typedNoteHeight,
    )
}
