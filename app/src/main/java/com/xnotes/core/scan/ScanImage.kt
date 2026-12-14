package com.xnotes.core.scan

import kotlin.math.floor

/**
 * A picture as packed ARGB pixels, row by row. It is the one image type the scan steps share, so
 * they stay free of Android bitmaps and can be tested on the JVM.
 */
class ScanImage(val width: Int, val height: Int, val argb: IntArray = IntArray(width * height)) {
    init {
        require(width > 0 && height > 0) { "Empty picture" }
        require(argb.size == width * height) { "Pixel count does not match the size" }
    }

    operator fun get(x: Int, y: Int): Int = argb[y * width + x]

    operator fun set(x: Int, y: Int, value: Int) { argb[y * width + x] = value }

    /** Brightness 0..255 of every pixel (Rec. 601 weights). */
    fun luma(): IntArray = IntArray(argb.size) { luma(argb[it]) }

    /** This picture shrunk so its longer side is at most [maxSide], averaging whole blocks of pixels; itself when already small. */
    fun downscaled(maxSide: Int): ScanImage {
        val longer = maxOf(width, height)
        if (longer <= maxSide) return this
        val scale = maxSide.toDouble() / longer
        val w = (width * scale).toInt().coerceAtLeast(1)
        val h = (height * scale).toInt().coerceAtLeast(1)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = (y.toDouble() / h * height).toInt()
            val y1 = ((y + 1).toDouble() / h * height).toInt().coerceIn(y0 + 1, height)
            for (x in 0 until w) {
                val x0 = (x.toDouble() / w * width).toInt()
                val x1 = ((x + 1).toDouble() / w * width).toInt().coerceIn(x0 + 1, width)
                var a = 0; var r = 0; var g = 0; var b = 0
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val p = argb[yy * width + xx]
                    a += p ushr 24; r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
                }
                val n = (y1 - y0) * (x1 - x0)
                out[y * w + x] = pack(a / n, r / n, g / n, b / n)
            }
        }
        return ScanImage(w, h, out)
    }

    /** This picture turned clockwise by [quarterTurns] quarter turns (any integer; negative turns anticlockwise). */
    fun rotated(quarterTurns: Int): ScanImage {
        val t = ((quarterTurns % 4) + 4) % 4
        if (t == 0) return this
        val w = if (t == 2) width else height
        val h = if (t == 2) height else width
        val out = IntArray(w * h)
        for (y in 0 until height) for (x in 0 until width) {
            val p = argb[y * width + x]
            when (t) {
                1 -> out[x * w + (height - 1 - y)] = p
                2 -> out[(height - 1 - y) * w + (width - 1 - x)] = p
                else -> out[(width - 1 - x) * w + y] = p
            }
        }
        return ScanImage(w, h, out)
    }

    /** The colour at the real position ([x], [y]) by bilinear blending; positions outside are clamped to the edge. */
    fun sample(x: Double, y: Double): Int {
        val fx = x.coerceIn(0.0, (width - 1).toDouble())
        val fy = y.coerceIn(0.0, (height - 1).toDouble())
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        val x1 = minOf(x0 + 1, width - 1)
        val y1 = minOf(y0 + 1, height - 1)
        val tx = fx - x0
        val ty = fy - y0
        val p00 = argb[y0 * width + x0]; val p10 = argb[y0 * width + x1]
        val p01 = argb[y1 * width + x0]; val p11 = argb[y1 * width + x1]
        fun channel(shift: Int): Int {
            val top = ((p00 shr shift) and 0xFF) * (1 - tx) + ((p10 shr shift) and 0xFF) * tx
            val bottom = ((p01 shr shift) and 0xFF) * (1 - tx) + ((p11 shr shift) and 0xFF) * tx
            return (top * (1 - ty) + bottom * ty + 0.5).toInt().coerceIn(0, 255)
        }
        return pack(255, channel(16), channel(8), channel(0))
    }

    companion object {
        fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

        fun luma(p: Int): Int = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000

        /** An opaque grey of brightness [v]. */
        fun grey(v: Int): Int = pack(255, v, v, v)
    }
}
