package com.xnotes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xnotes.core.scan.ScanPoint
import com.xnotes.core.scan.ScanQuad
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.min

/**
 * A photo with the four corners of its page drawn on it as handles. A finger down near a handle
 * picks it up and carries it, kept a little off the fingertip so the corner stays in view; the page
 * outline follows. [quad] holds the corners as fractions of the picture.
 */
@Composable
internal fun ScanCornerEditor(image: ImageBitmap, quad: ScanQuad, onQuad: (ScanQuad) -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalPalette.current.accent.toComposeColor()
    val currentQuad by rememberUpdatedState(quad)
    val currentOnQuad by rememberUpdatedState(onQuad)
    Box(modifier) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Canvas(
            Modifier.fillMaxSize().pointerInput(image) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val frame = pictureFrame(size, image)
                    val points = currentQuad.corners.map { frame.at(it) }
                    val hit = points.indices.minByOrNull { (points[it] - down.position).getDistance() } ?: return@awaitEachGesture
                    if ((points[hit] - down.position).getDistance() > GRAB.dp.toPx()) return@awaitEachGesture
                    down.consume()
                    val grip = points[hit] - down.position
                    drag(down.id) { change ->
                        val to = change.position + grip
                        currentOnQuad(
                            currentQuad.withCorner(
                                hit,
                                ScanPoint(
                                    ((to.x - frame.left) / frame.width).toDouble().coerceIn(0.0, 1.0),
                                    ((to.y - frame.top) / frame.height).toDouble().coerceIn(0.0, 1.0),
                                ),
                            ),
                        )
                        change.consume()
                    }
                }
            },
        ) {
            val frame = pictureFrame(IntSize(size.width.toInt(), size.height.toInt()), image)
            val points = quad.corners.map { frame.at(it) }
            val outline = Path().apply {
                moveTo(points[0].x, points[0].y)
                for (i in 1..3) lineTo(points[i].x, points[i].y)
                close()
            }
            drawPath(outline, accent.copy(alpha = 0.14f))
            drawPath(outline, accent, style = Stroke(width = 2.5.dp.toPx()))
            for (p in points) {
                drawCircle(Color.White, HANDLE.dp.toPx(), p)
                drawCircle(accent, HANDLE.dp.toPx(), p, style = Stroke(width = 3.dp.toPx()))
            }
        }
    }
}

/** Where a picture sits inside its box when scaled to fit and centred. */
private class PictureFrame(val left: Float, val top: Float, val width: Float, val height: Float) {
    fun at(p: ScanPoint) = Offset(left + p.x.toFloat() * width, top + p.y.toFloat() * height)
}

private fun pictureFrame(box: IntSize, image: ImageBitmap): PictureFrame {
    val scale = min(box.width.toFloat() / image.width, box.height.toFloat() / image.height)
    val w = image.width * scale
    val h = image.height * scale
    return PictureFrame((box.width - w) / 2f, (box.height - h) / 2f, w, h)
}

private const val GRAB = 56
private const val HANDLE = 11
