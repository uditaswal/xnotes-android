package com.xnotes.core.md

import com.xnotes.core.model.Stroke

/** Recognizes the strokes of one page, or leaves them for the exporter to render. */
fun interface HandwritingText {
    fun recognize(strokes: List<Stroke>): String?
}
