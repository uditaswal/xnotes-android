package com.xnotes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import com.xnotes.core.template.SketchBlock
import com.xnotes.core.template.TemplateSketch
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/** Sketches already read, so reopening the gallery draws its cards at once. */
private object SketchCache {
    val map = ConcurrentHashMap<String, List<SketchBlock>>()
}

/** The block sketch of typed template [asset], null until it is read off the main thread. */
@Composable
internal fun rememberTemplateSketch(asset: String?): State<List<SketchBlock>?> {
    val context = LocalContext.current
    return produceState(asset?.let { SketchCache.map[it] }, asset) {
        if (asset == null) return@produceState
        value = SketchCache.map[asset] ?: withContext(Dispatchers.IO) {
            runCatching {
                // The raw file, not the dated one: the sketch only needs its shape.
                val text = context.assets.open("md_templates/$asset").bufferedReader().use { it.readText() }
                TemplateSketch.of(text)
            }.getOrNull()
        }?.also { SketchCache.map[asset] = it }
    }
}

/**
 * A small drawing of a typed template's structure on a 100 by 130 grid: title bar, section marks,
 * tick boxes, table grids and callout panels, in the theme's own tokens, so it reads in light and
 * dark. The grid scales to whatever width the card gives it.
 */
@Composable
internal fun TemplateSketchThumb(blocks: List<SketchBlock>, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val ink = palette.text.toComposeColor().copy(alpha = 0.78f)
    val dim = palette.textDim.toComposeColor().copy(alpha = 0.42f)
    val accent = palette.accent.toComposeColor()
    val line = palette.border.toComposeColor()
    Canvas(modifier) { drawSketch(blocks, ink, dim, accent, line) }
}

private const val GRID_W = 100f
private const val GRID_H = 130f
private const val PAD = 9f

private fun DrawScope.drawSketch(blocks: List<SketchBlock>, ink: Color, dim: Color, accent: Color, line: Color) {
    val s = size.width / GRID_W
    val cw = GRID_W - 2 * PAD
    fun bar(x: Float, y: Float, w: Float, h: Float, color: Color) =
        drawRoundRect(color, Offset(x * s, y * s), Size(w * s, h * s), CornerRadius(min(h / 2, 1.2f) * s))
    var y = 11f
    for (b in blocks) {
        if (y > GRID_H - 8f) break
        when (b) {
            SketchBlock.Title -> { bar(PAD, y, cw * 0.55f, 5f, ink); y += 9f }
            SketchBlock.Heading -> { y += 2.5f; bar(PAD, y, cw * 0.36f, 2.8f, accent.copy(alpha = 0.9f)); y += 5.8f }
            is SketchBlock.Text -> {
                val widths = floatArrayOf(0.95f, 0.82f, 0.6f)
                for (j in 0 until min(b.lines, 3)) { bar(PAD, y, cw * widths[j], 1.8f, dim); y += 3.6f }
                y += 1.5f
            }
            is SketchBlock.Check -> {
                drawRoundRect(dim, Offset(PAD * s, (y - 0.4f) * s), Size(3.2f * s, 3.2f * s), CornerRadius(0.9f * s), style = Stroke(0.5f * s))
                bar(PAD + 5.5f, y + 0.3f, cw * 0.62f, 1.8f, dim)
                y += 5.2f
            }
            SketchBlock.Bullet -> {
                drawCircle(accent, 0.9f * s, Offset((PAD + 1.4f) * s, (y + 1.2f) * s))
                bar(PAD + 5f, y + 0.3f, cw * 0.6f, 1.8f, dim)
                y += 4.6f
            }
            is SketchBlock.Table -> {
                val rows = min(b.rows, 6)
                val h = rows * 4.6f
                drawRoundRect(line, Offset(PAD * s, y * s), Size(cw * s, h * s), CornerRadius(1.6f * s), style = Stroke(0.5f * s))
                bar(PAD, y, cw, 4.6f, accent.copy(alpha = 0.16f))
                for (r in 1 until rows) drawLine(line, Offset(PAD * s, (y + r * 4.6f) * s), Offset((PAD + cw) * s, (y + r * 4.6f) * s), 0.4f * s)
                for (c in 1 until b.columns) {
                    val x = PAD + cw * c / b.columns
                    drawLine(line, Offset(x * s, y * s), Offset(x * s, (y + h) * s), 0.4f * s)
                }
                y += h + 3.5f
            }
            is SketchBlock.Callout -> {
                val n = min(b.lines, 3)
                val h = 4f + 3.4f * n
                drawRoundRect(accent.copy(alpha = 0.14f), Offset(PAD * s, y * s), Size(cw * s, h * s), CornerRadius(1.6f * s))
                bar(PAD, y, 1.5f, h, accent)
                val widths = floatArrayOf(0.7f, 0.55f, 0.62f)
                for (j in 0 until n) bar(PAD + 4.5f, y + 2.6f + j * 3.4f, cw * widths[j], 1.7f, dim)
                y += h + 3.5f
            }
            SketchBlock.Rule -> { drawLine(line, Offset(PAD * s, (y + 1f) * s), Offset((PAD + cw) * s, (y + 1f) * s), 0.4f * s); y += 4f }
        }
    }
}
