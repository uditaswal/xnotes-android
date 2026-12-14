package com.xnotes.core.scan

/** How a scanned page is toned. */
enum class ScanFilter {
    /** The photo as taken. */
    ORIGINAL,

    /** Colour with the tint of the light removed, so the paper reads white. */
    COLOUR,

    /** The same levels in greys only. */
    GREYSCALE,

    /** Black ink on white paper, however unevenly the page was lit (an adaptive threshold). */
    DOCUMENT,
}

/** The tone filters, each a pure function of a picture. */
object ScanFilters {
    fun apply(image: ScanImage, filter: ScanFilter): ScanImage = when (filter) {
        ScanFilter.ORIGINAL -> image
        ScanFilter.COLOUR -> colour(image)
        ScanFilter.GREYSCALE -> greyscale(image)
        ScanFilter.DOCUMENT -> document(image)
    }

    /**
     * White balance: each channel scaled so the level most of the page has (its 85th percentile, the
     * paper on a page of text) reads white. Ink keeps its hue; only the tint of the light is removed.
     */
    fun colour(image: ScanImage): ScanImage {
        val whites = IntArray(3)
        for (c in 0 until 3) {
            val shift = 16 - 8 * c
            val histogram = IntArray(256)
            for (p in image.argb) histogram[(p shr shift) and 0xFF]++
            whites[c] = percentile(histogram, image.argb.size, PAPER_SHARE).coerceAtLeast(1)
        }
        val out = IntArray(image.argb.size)
        for (i in out.indices) {
            val p = image.argb[i]
            var packed = 0xFF shl 24
            for (c in 0 until 3) {
                val shift = 16 - 8 * c
                packed = packed or ((((p shr shift) and 0xFF) * 255 / whites[c]).coerceAtMost(255) shl shift)
            }
            out[i] = packed
        }
        return ScanImage(image.width, image.height, out)
    }

    /** Brightness only, scaled so the paper level reads white. */
    fun greyscale(image: ScanImage): ScanImage {
        val grey = image.luma()
        val histogram = IntArray(256)
        for (v in grey) histogram[v]++
        val white = percentile(histogram, grey.size, PAPER_SHARE).coerceAtLeast(1)
        return ScanImage(image.width, image.height, IntArray(grey.size) { ScanImage.grey((grey[it] * 255 / white).coerceAtMost(255)) })
    }

    /**
     * Black or white by comparing each pixel with the mean of the window around it (a square about
     * a sixteenth of the page). A pixel more than [sensitivity] below that mean is ink. The mean
     * comes from an integral image, so the cost does not grow with the window.
     */
    fun document(image: ScanImage, sensitivity: Double = 0.12): ScanImage {
        val w = image.width
        val h = image.height
        val grey = image.luma()
        val stride = w + 1
        // Sums may wrap for a very large page; the differences below stay correct under wrapping.
        val integral = IntArray(stride * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                row += grey[y * w + x]
                integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + row
            }
        }
        val radius = (minOf(w, h) / 32).coerceAtLeast(7)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = (y - radius).coerceAtLeast(0)
            val y1 = (y + radius + 1).coerceAtMost(h)
            for (x in 0 until w) {
                val x0 = (x - radius).coerceAtLeast(0)
                val x1 = (x + radius + 1).coerceAtMost(w)
                val sum = integral[y1 * stride + x1] - integral[y0 * stride + x1] - integral[y1 * stride + x0] + integral[y0 * stride + x0]
                val mean = sum.toDouble() / ((x1 - x0) * (y1 - y0))
                out[y * w + x] = if (grey[y * w + x] < mean * (1 - sensitivity)) BLACK else WHITE
            }
        }
        return ScanImage(w, h, out)
    }

    private const val PAPER_SHARE = 0.85
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** The level below which [fraction] of the [total] counted values lie. */
    private fun percentile(histogram: IntArray, total: Int, fraction: Double): Int {
        val goal = total * fraction
        var seen = 0.0
        for (level in 0 until 256) {
            seen += histogram[level]
            if (seen >= goal) return level
        }
        return 255
    }
}
