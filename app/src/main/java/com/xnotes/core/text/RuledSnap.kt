package com.xnotes.core.text

import kotlin.math.ceil

/** The paper's horizontal rulings, in the coordinate space used for text layout. */
data class RuledSnap(val step: Double, val origin: Double = 0.0) {
    init {
        require(step.isFinite() && step > 0.0 && origin.isFinite())
    }

    fun atOrAfter(y: Double): Double = origin + roundHeight(y - origin)

    fun roundHeight(height: Double): Double = ceil(height / step - 1e-9) * step

    fun baseline(top: Double, ascent: Double): Double = atOrAfter(top + ascent)

    fun lineStep(ascent: Double, descent: Double): Double = roundHeight(ascent + descent).coerceAtLeast(step)
}
