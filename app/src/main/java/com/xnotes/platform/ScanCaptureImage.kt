package com.xnotes.platform

import android.graphics.Bitmap
import com.xnotes.core.scan.ScanFilter
import com.xnotes.core.scan.ScanFilters
import com.xnotes.core.scan.ScanImage
import com.xnotes.core.scan.ScanPageFinder
import com.xnotes.core.scan.ScanQuad
import com.xnotes.core.scan.ScanWarp
import java.io.ByteArrayOutputStream
import java.io.File

/** The step between Android bitmaps and the pure scan code in `core/scan`. Call off the UI thread. */
internal object ScanCaptureImage {
    /** The picture file at [file], no longer than [maxSide] on its long side, or null when unreadable. */
    fun load(file: File, maxSide: Int): ScanImage? {
        val bitmap = ImageDecoder.decodeSampledFile(file.path, maxSide, maxSide) ?: return null
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            ScanImage(bitmap.width, bitmap.height, pixels)
        } finally {
            bitmap.recycle()
        }
    }

    fun toBitmap(image: ScanImage): Bitmap =
        Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888)

    /** Where the paper is in [preview]: the finder's answer, or the whole picture pulled in a little when it finds none. */
    fun detect(preview: ScanImage): ScanQuad = ScanPageFinder.find(preview) ?: ScanQuad.full(FALLBACK_MARGIN)

    /**
     * The page inside [corners] of [source], straightened, toned with [filter] and turned by [turns]
     * quarter turns, no longer than [maxSide]. A corner set that cannot be warped (crossed corners)
     * shows the whole picture instead of failing.
     */
    fun render(source: ScanImage, corners: ScanQuad, filter: ScanFilter, turns: Int, maxSide: Int): ScanImage {
        val pixels = corners.scaled(source.width.toDouble(), source.height.toDouble())
        val flat = if (pixels.isConvex()) {
            runCatching { ScanWarp.flatten(source, pixels, maxSide) }.getOrNull()
        } else null
        val page = flat ?: source.downscaled(maxSide)
        return ScanFilters.apply(page, filter).rotated(turns)
    }

    fun jpeg(image: ScanImage, quality: Int): ByteArray {
        val bitmap = toBitmap(image)
        try {
            val out = ByteArrayOutputStream(image.width * image.height / 8)
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "JPEG would not encode" }
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private const val FALLBACK_MARGIN = 0.04
}
