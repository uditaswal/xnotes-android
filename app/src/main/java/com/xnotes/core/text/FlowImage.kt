package com.xnotes.core.text

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.ImageData

/** An image anchored to one character of the flow. Its source can be shared by undo snapshots. */
data class FlowImage(
    val id: String,
    val source: ImageData,
    val orientation: Int,
    val width: Double,
    val caption: String = "",
) {
    val assetName: String get() = "assets/image-flow-$id"

    private val aspect: Double get() = if (orientation % 180 == 0) {
        source.width.toDouble() / source.height
    } else {
        source.height.toDouble() / source.width
    }

    fun widthIn(column: Double): Double = minOf(width, column, MAX_HEIGHT * aspect)

    fun rect(x: Double, baseline: Double, displayedWidth: Double, captionHeight: Double): Rect {
        val height = displayedWidth / aspect
        return Rect(x, baseline - captionHeight - height, displayedWidth, height)
    }

    fun heightAt(displayedWidth: Double): Double = displayedWidth / aspect

    companion object {
        const val CHARACTER = '\uFFFC'
        const val MIN_WIDTH = 24.0
        const val MAX_WIDTH = 1200.0
        private const val MAX_HEIGHT = 640.0
    }
}
