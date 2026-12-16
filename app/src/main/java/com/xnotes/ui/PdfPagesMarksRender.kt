package com.xnotes.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.legal.PlacedMark
import com.xnotes.core.legal.StampAnchor
import com.xnotes.core.legal.watermarkAngle
import com.xnotes.core.legal.watermarkScale
import com.xnotes.core.legal.PdfMarkSource
import com.xnotes.core.legal.stylePdfMark
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextItem
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import kotlin.math.max

/** What a watermark shows. */
internal sealed interface WatermarkArt {
    data class Words(val text: String) : WatermarkArt
    class Picture(val bytes: ByteArray) : WatermarkArt
}

/** Everything the three mark tools draw as one watermark. */
internal data class WatermarkLook(
    val art: WatermarkArt, val diagonal: Boolean, val opacity: Double,
    val colour: Rgba = Rgba(110, 110, 110), val underline: Boolean = false, val sizePt: Double = 100.0,
)

private const val WATERMARK_GREY = 110
private const val BITMAP_TEXT_PX = 180f
private const val BITMAP_PICTURE_PX = 1600

/** Text marks (headers, footers, page numbers) as items, one per [marks] entry; null when one cannot fit. */
internal fun buildTextMarkItems(
    editor: Editor,
    pages: List<Page>,
    marks: List<PlacedMark>,
    sizePt: Double,
    measurer: TextMeasurer,
    source: PdfMarkSource? = null,
): List<Pair<Page, CanvasItem>>? {
    val dpi = editor.state.document.dpi
    return marks.map { mark ->
        val page = pages[mark.pageIndex]
        val item = TextItem(
            Pt(0.0, 0.0), text = mark.text, rgba = Rgba(0, 0, 0, 255),
            pointSize = sizePt * dpi / 150.0, face = FontFace.SANS,
            measurer = measurer, autoWidth = true,
        )
        if (source != null) item.stylePdfMark(source)
        val offset = mark.anchor.place(editor.state.footprint(page), item.paintBounds(), dpi / 4.0) ?: return null
        item.translate(offset.x, offset.y)
        page to item
    }
}

/** A watermark on each of [targets] (page indices into [pages]); null when the picture cannot be read. */
internal fun buildWatermarkItems(
    pages: List<Page>,
    targets: List<Int>,
    look: WatermarkLook,
    measurer: TextMeasurer,
    dir: File,
): List<Pair<Page, CanvasItem>>? {
    val angle = watermarkAngle(look.diagonal)
    val alpha = (look.opacity.coerceIn(0.05, 1.0) * 255).toInt()
    val art = look.art
    // Flat words stay real text, so they can be searched and selected in the saved PDF.
    if (art is WatermarkArt.Words && angle == 0.0) {
        return targets.map { index ->
            val page = pages[index]
            val probe = flatWords(art.text, 100.0, alpha, measurer, look)
            val bounds = probe.paintBounds()
            val scale = watermarkScale(bounds.w, bounds.h, 0.0, page.width, page.height, (0.8 * look.sizePt / 100.0).coerceIn(0.05, 0.95))
            val item = flatWords(art.text, 100.0 * scale, alpha, measurer, look)
            val box = item.paintBounds()
            item.translate(page.width / 2.0 - box.centerX, page.height / 2.0 - box.centerY)
            page to item
        }
    }
    val bitmap = when (art) {
        is WatermarkArt.Words -> wordsBitmap(art.text, alpha, look)
        is WatermarkArt.Picture -> pictureBitmap(art.bytes, alpha)
    } ?: return null
    val file = runCatching {
        File.createTempFile("mark", null, dir).also { out ->
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }.getOrNull()
    val data = file?.let { ImageData(it, bitmap.width, bitmap.height) }
    bitmap.recycle()
    if (data == null) return null
    return targets.map { index ->
        val page = pages[index]
        val share = if (art is WatermarkArt.Words) (0.8 * look.sizePt / 100.0).coerceIn(0.05, 0.95) else 0.6
        val scale = watermarkScale(data.width.toDouble(), data.height.toDouble(), angle, page.width, page.height, share)
        val w = data.width * scale
        val h = data.height * scale
        val rect = Rect((page.width - w) / 2.0, (page.height - h) / 2.0, w, h)
        page to ImageItem(data, rect, angle = angle)
    }
}

private fun flatWords(text: String, pointSize: Double, alpha: Int, measurer: TextMeasurer, look: WatermarkLook) = TextItem(
    Pt(0.0, 0.0), text = text, rgba = look.colour.copy(a = alpha),
    pointSize = pointSize, face = FontFace.SANS, measurer = measurer, autoWidth = true,
).also { item ->
    if (look.underline) {
        for (p in item.flow.paragraphs) {
            for (r in p.runs) r.style = r.style.copy(underline = true)
            p.touch()
        }
        item.flow.touch()
        item.reflow()
    }
}

private fun wordsBitmap(text: String, alpha: Int, look: WatermarkLook): Bitmap? {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = (BITMAP_TEXT_PX * 3f).coerceAtMost(8000f / (text.length.coerceAtLeast(1) * 1.2f))
        isFakeBoldText = true
        isUnderlineText = look.underline
        color = look.colour.copy(a = alpha).toArgb()
    }
    val pad = 24
    val width = paint.measureText(text).toInt() + pad * 2
    val metrics = paint.fontMetrics
    val height = (metrics.descent - metrics.ascent).toInt() + pad * 2
    if (width <= pad * 2 || width > 8000 || height <= 0) return null
    return runCatching {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            AndroidCanvas(it).drawText(text, pad.toFloat(), pad - metrics.ascent, paint)
        }
    }.getOrNull()
}

private fun pictureBitmap(bytes: ByteArray, alpha: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > BITMAP_PICTURE_PX) sample *= 2
    val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also {
        AndroidCanvas(it).drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha })
        source.recycle()
    }
}.getOrNull()

/** One mark as the preview draws it. */
internal class PreviewMark(
    val text: String, val anchor: StampAnchor, val sizePt: Double,
    val colour: Rgba = Rgba(0, 0, 0), val underline: Boolean = false,
)

/**
 * A small sheet that shows where the marks will land, from the page's own proportions. The
 * type is drawn close to the size the saved page gets, not exactly.
 */
@Composable
internal fun PdfMarksPreview(page: Page, dpi: Int, marks: List<PreviewMark>, watermark: WatermarkLook?) {
    val palette = LocalPalette.current
    val ratio = (page.width / page.height).toFloat().coerceIn(0.4f, 2.5f)
    val bitmap = remember(watermark) {
        (watermark?.art as? WatermarkArt.Picture)?.let { picture ->
            pictureBitmap(picture.bytes, 255)
        }
    }
    Canvas(
        Modifier.widthIn(max = 220.dp).fillMaxWidth().aspectRatio(ratio)
            .background(Color.White)
            .border(1.dp, palette.border.toComposeColor()),
    ) {
        val scale = (size.width / page.width).toFloat()
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            watermark?.let { drawWatermark(native, it, bitmap, page, scale) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK }
            val margin = dpi / 4f * scale
            for (mark in marks) {
                paint.color = mark.colour.toArgb()
                paint.isUnderlineText = mark.underline
                paint.textSize = (mark.sizePt * dpi / 150.0 * scale).toFloat().coerceAtLeast(4f)
                val width = paint.measureText(mark.text)
                val x = when (mark.anchor) {
                    StampAnchor.TOP_LEFT, StampAnchor.BOTTOM_LEFT -> margin
                    StampAnchor.TOP_CENTER, StampAnchor.BOTTOM_CENTER -> (size.width - width) / 2f
                    StampAnchor.TOP_RIGHT, StampAnchor.BOTTOM_RIGHT -> size.width - margin - width
                }
                val top = mark.anchor.name.startsWith("TOP")
                val y = if (top) margin - paint.fontMetrics.ascent else size.height - margin - paint.fontMetrics.descent
                native.drawText(mark.text, x, y, paint)
            }
        }
    }
}

private fun drawWatermark(canvas: AndroidCanvas, look: WatermarkLook, picture: Bitmap?, page: Page, scale: Float) {
    val angle = watermarkAngle(look.diagonal)
    val alpha = (look.opacity.coerceIn(0.05, 1.0) * 255).toInt()
    val centreX = (page.width * scale / 2).toFloat()
    val centreY = (page.height * scale / 2).toFloat()
    canvas.save()
    canvas.rotate(Math.toDegrees(angle).toFloat(), centreX, centreY)
    when (val art = look.art) {
        is WatermarkArt.Words -> {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 100f
                isFakeBoldText = true
                color = look.colour.copy(a = alpha).toArgb()
                isUnderlineText = look.underline
            }
            val width = paint.measureText(art.text.ifEmpty { " " })
            val fit = watermarkScale(width.toDouble(), 100.0, angle, page.width * scale.toDouble(), page.height * scale.toDouble(), (0.8 * look.sizePt / 100.0).coerceIn(0.05, 0.95))
            paint.textSize = (100.0 * fit).toFloat()
            val shown = paint.measureText(art.text)
            canvas.drawText(art.text, centreX - shown / 2f, centreY - (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2f, paint)
        }
        is WatermarkArt.Picture -> if (picture != null) {
            val fit = watermarkScale(
                picture.width.toDouble(), picture.height.toDouble(), angle,
                page.width * scale.toDouble(), page.height * scale.toDouble(), 0.6,
            ).toFloat()
            val w = picture.width * fit
            val h = picture.height * fit
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
            canvas.drawBitmap(picture, null, android.graphics.RectF(centreX - w / 2, centreY - h / 2, centreX + w / 2, centreY + h / 2), paint)
        }
    }
    canvas.restore()
}
